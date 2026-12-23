# 标准交接：世界书下线 + 视觉设定集 / LLM 导演预设改造（阶段一真机核心链路通过）

## 最新状态补充（2026-12-17 · 测试暂停，交由其他 AI 接手）

- 手机新会话在分析前显示 `1 条生效设定 · 导演：Tag 词组风格`；2 镜文本规划成功。审核弹层里的最终正向词为英文逗号标签，以 `masterpiece, best quality, very aesthetic, absurdres` 开头；负向词显示为预设负面词与模型默认负面词合并。可确认 Tag 导演预设进入实际文本分析并影响最终提示词格式/前缀。
- 世界书会话摘要报告 1 条有效设定；代码中常驻条目位于独立 SYSTEM 消息槽。当前设备详情页未展示 `FrozenPrompt.promptSources` / 原始请求快照，故这条具体设定的内容级注入尚未在设备端独立核实；记录为部分验证。
- 本轮只请求文本规划，没有确认审核、没有生图、没有采用或修改正文。新测试会话保留 2 镜待审核；既有插图保持不变。
- 补充纠正：本轮进入镜头 2 详情并查看最终提示词和冻结参数，但尚未滚动到来源列表，不能断言界面没有来源区。用户要求暂停后已停止手机操作，手机停在镜头 2 详情。接手者可先继续滚动详情，核对“提示词来源”中的导演预设、常驻视觉设定名称/ID，无需重新分析或审核/生成。
- 更正观察：后续确已在详情里连续上滑，显示最终正负词与冻结参数，但屏幕仍未出现来源列表。无法区分冻结来源为空还是安装包界面不含来源区；建议接手时先查明 UI 能力，再核对已有会话记录/导出数据中的 promptSources 与 loreHits，避免无谓重跑分析。
- 证据边界：画质前缀与负向合并由本地代码完成，证明预设参与最终组装，但不单独证明 systemPrompt 被模型遵循。当前使用内置“Tag 词组风格”，不是附件中超长且未保存的 LLM 预设；附件预设本轮未验证。具体世界书正文的请求级命中与语义影响仍待核验。
- 本轮未修改应用代码，未运行 Gradle 测试/构建，未提交/推送。工作树已有大量未提交改动，禁止 reset/clean 或自动提交。后续测试交给其他 AI，按用户新授权继续。
## 最新状态补充（2026-12-16 23:10 · FilmMaster 条目持久化复测）

- 真机恢复检查时，设定集页已有 1 条「电影大师 DNA · 精简视觉规则」（蓝灯常驻 · 本书），正文完整且与仓库本轮生成的 353 字短版文件不同；没有重复导入、编辑或删除。
- 对应用执行 `am force-stop` 并重新启动，再次打开同一本书的智绘中心后，该条目和完整正文仍在；持久化验证通过。未执行新的文本分析或生图请求。
- 新文件 `FilmMaster_DNA_精简视觉设定集.json` 仍只在下载目录与手机下载目录，未导入。后续应以应用已存条目作为已有数据，避免重复导入；源附件不变。
## 最新状态补充（2026-12-16 23:00 · FilmMaster 静态精简版预览通过）

- 工作树 `MoRead-worktrees/novelai-worldbook`，分支 `feature/novelai-worldbook-rebuild`，HEAD `c5089f7`；保留所有既有未提交改动，本轮未提交、未推送。
- 新建 `FilmMaster_DNA_精简视觉设定集.json`：根据 `电影大师变量正式版 (1).json` 中的静态规则重写为 1 条常驻视觉设定（正文 353 字符），涵盖角色稳定外观、当前状态优先级、多人画面构图与提示词去冲突。没有复制/执行 EJS、TavernHelper、DNA 变量更新、JSON Patch 或成人状态模板。
- JSON 本地结构/长度/脚本标记检查通过；副本写入下载目录并推送至手机 `6e2aaa98`。真机导入预览显示 1/1 条、标题和正文可读；额外显示通用警告「部分酒馆字段已保留为源数据，但对应的触发/递归语义不会执行」。停在预览页，未点「导入所选」，手机设定未改变。
- 本轮未运行 Gradle 测试或构建；导入预览验证通过。下一步若需启用，用户可在应用中完成最终导入；原附件没有改动。

## 最新状态（2026-12-16 21:35）

- 工作树仍为 feature/novelai-worldbook-rebuild / HEAD c5089f7；保留所有原有未提交改动，本轮只修宏正则、新增设备回归测试、清理临时诊断日志并更新进度；未提交、未推送。
- ST 导入设备故障已定位并修复：Android ICU 拒绝原始宏正则中的裸 } 并抛 PatternSyntaxException。两导入器现显式转义闭括号。Android 17 真机仪器回归修复前复现、修复后通过；性能包已重建并安装，SHA-256 CB70BF75CCB2DABF7DA0C67988130A7695F9E6D8E74AEBE3FFBCD4A4A8125DD4。
- 两个新附件均未保存：电影大师文件是 TavernHelper script 而非包含 entries 的世界书；LLM 预设实际导入触发 12,000 字上限提示。前者需要独立分析脚本包格式并明确安全转换规则，后者须用户在来源侧精简；不得执行脚本或静默截断提示词。
- 临时 [DEBUG-st-import-7c2e] 日志已移除；日志不包含附件正文。手机既有应用数据与条目保持不变。
- 下一步：对预设人工精简后的副本再测导入预览；如需支持电影大师脚本包，先只读分析 JSON schema，设计明确提取 data 内视觉字段的适配和预览，绝不执行 TavernHelper JS；独立排查 NovelAI Key 切换显示问题。

- 交接时间：2026-12-16 17:40（16:18 初版，17:20 真机阻断记录，17:40 核心链路通过）
- 工作树：`D:/1_ze zhuan yong/日用软件开发/MoRead-worktrees/novelai-worldbook`，分支 `feature/novelai-worldbook-rebuild`，HEAD 仍 `c5089f7`（未提交、未推送）
- 当前结论：**阶段一已在真机跑通“分析 → 待审核 → 生成 → 采用”并验证重启持久化；方案默认选择已修复，真实文本/生图调用已发生；Key 切换后像消失的问题仍未修，阶段二/三未开始。**

## 1. 目标与背景

- 主人 15:48 确认：删除当前项目「世界书」全部功能，改三层架构：**小说正文 + 视觉设定集（Visual Lorebook）+ LLM 导演预设（Director Preset）**；阶段二做 SillyTavern 世界书/LLM 预设导入适配；阶段三做阅读页提取设定与生图前预览弹窗。
- 用户已确认的 5 个决策（见 `docs/design/visual-lorebook-director-preset-redesign-20261216.md`）：
  1. 滑动窗口默认 **400 字 / ≤3 段**（可配 300–500）；
  2. 两套内置预设由实施者起草**英文默认稿**（含视觉提纯 / 状态覆盖 / 目标模型语法三段硬约束）；
  3. 旧 `worldbooks.json` / `sessions-v1.json` **静置不读不删**、不迁移；新文件 `lore-v1.json` / `sessions-v2.json`；
  4. 新管线用**单 prompt**（导演 LLM 直接出整段提示词；已锁角色外貌/服装作为附加 System 槽 + 参考图），不再保留 V4.5 逐角色字段拼装 / 画面控件 / 单镜头规则覆盖；
  5. 阶段三「确认生成」弹窗等同一次**轻量审核**（改词后保存编辑 + 通过审核 + 提交生图）。
- 要求：**按阶段一→二→三顺序**；每阶段编译通过且核心逻辑可测试再进入下一阶段；先读代码再动手（已执行）。

## 2. 已完成进展（阶段一）

### 新增文件
- `ai/lorebook/LoreModels.kt`：`LoreEntry`（id/title/scope(GLOBAL|BOOK)/bookId/isConstant/enabled/keys/secondaryKeys/selectiveLogic(AND_ANY/AND_ALL/NOT_ANY/NOT_ALL)/useRegex/order/content/source/macroWarnings/createdAt/updatedAt）、`LoreLibrary`、`LoreSnapshot`、`ActiveLore`、`LoreHits`。
- `ai/lorebook/LoreMatcher.kt`：窗口 `windowBefore(body,start,readableEnd,400,3)`（限定已读边界、段落对齐）、子串/正则匹配（IGNORE_CASE、长度上限、非法正则 warning）、次级键四逻辑、蓝灯/绿灯按 order 排序。
- `core/lorebook/LoreRepository.kt`：私有 JSON（`nai-lorebook/lore-v1.json`）+ 原子写/备份/schemaVersion 校验；`list/upsert/delete/setEnabled/snapshot(bookId)`；snapshot 含启用的 global+book 条目与 sha256 指纹。
- `ai/director/DirectorModels.kt`：`DirectorPreset`、`DirectorPresetSnapshot`、`DirectorModelType(TAG|NATURAL_LANGUAGE)`、`DirectorPresets.builtIn()`（`builtin-tag` / `builtin-natural` 两套英文 systemPrompt，含三段硬约束；prefix/negative）。
- `ai/director/DirectorPromptBuilder.kt`：五层槽位拼装、Assistant prefill、输出清洗（围栏/回显 prefill/标签归一化）、`composePositive`（qualityPrefix + scene）、`composeNegative`（preset 负面词 + 模型默认负面去重）。
- `core/director/DirectorPresetStore.kt`：`nai-director/director-presets-v1.json`，内置预设自动补齐，activePresetId/followModelType，CRUD、setFollowModelType、resolve()。
- 设计/审计文档：`docs/design/visual-lorebook-director-preset-redesign-20261216.md`、`docs/handoffs/worldbook-behavior-audit-20261216.md`。

### 删除（旧世界书/控件相关）
- `ai/worldbook/*`、`core/worldbook/WorldbookRepository.kt`、`feature/worldbook/WorldbookScreen.kt`、`IllustrationCenterWorldbookSection.kt`、`IllustrationCenterDialogs.kt`（RuleOverrideDialog）、`PromptControls.kt`、`PromptControlsPanel.kt`；中英 `worldbook_strings.xml`；旧世界书测试类、IllustrationCenterWarningsTest。
- 便携包/导出中移除 worldbook 字段（`PortableBookPackage` schemaVersion 2）。

### 已改造的核心管线
- `GenerationSession.kt`：`GenerationSessionInput.lore: LoreSnapshot` + `director: DirectorPresetSnapshot`；`FrozenPrompt` 增 director / loreHits / targetModelType / qualityPrefix，`rulesFingerprint` → `loreFingerprint`；`PlannedShot.loreWindow`；删除 Rule*、ShotRuleOverride、FrozenRuleSource、controls。
- `NovelAiSessionPlanner.kt` 重写为 `VisualDirectorPlanner`：五层槽位 → 文本模型一次调用（prefill 尾条 ASSISTANT，端点拒绝时回退“无尾条 + 本地拼接”）→ `DirectorPlan(recipe, scene, hits)`；`freezeDirectedPrompt` 保留 NAI-10「最多一次英文整理 + 失败保留中文草稿」；`validateDirectedFields` 区分 TAG / NATURAL_LANGUAGE。
- `NovelAiSessionGateway.kt`：analyze 走 `freezeDirectedPrompt`，validateReview 走 `validateDirectedFields`，删除 applyControls。
- `SessionGateway.kt` / `IllustrationSessionService.kt`：删除 controls/ruleOverride/forShot，审核指纹改用 `lore.fingerprint`。
- `NovelAiIllustrationRuntime.kt`：`worldbooks` → `lore` + `directorPresets`，会话文件 `sessions-v2.json`；context/snapshot 注入 LoreSnapshot/DirectorSnapshot；create() 为每镜计算 loreWindow；`HostChapterContext` 改 lore/loreWarnings/directorName（HostInputMapping/HostModels 合并重写）。
- UI/状态已接通：`IllustrationUiState`、`IllustrationSessionUiMapper`、`IllustrationShotPage`、`IllustrationCenterShotDetail/Stages/CreateSection/Screen/ViewModel`、`ChapterPlanDialog`、`NovelAiIllustrationViewModel/Host`、`PortableBook*`、BookExportCoordinator；`IllustrationCenterViewModel.fromRoute` 仅保留旧 `"worldbook"` 路由到 `LORE` 的兼容映射。
- 新增 `IllustrationCenterLoreSection.kt` / `IllustrationCenterLoreDialogs.kt` / `VisualLoreLabels.kt`：设定集全局/本书分组、新增/编辑/删除、启停、导演预设切换与跟随模型、预设编辑和错误提示均已接入 ViewModel；`visual_lore_strings.xml`、`director_preset_strings.xml` 提供中英文案，旧世界书及规则文案已清理。
- 修正核心边界：`LoreMatcher` 在窗口从段落中间裁切时丢弃前导残缺段；`DirectorPromptBuilder.cleanOutput` 循环剥离围栏、标签、引号与回显 prefill；并修复视觉测试首屏滚动与补画测试的 `loreFingerprint` 夹具。

### 测试补齐
- 新增 `LoreMatcherTest`、`DirectorPromptBuilderTest`、`LoreRepositoryTest`、`DirectorPresetStoreTest`，共 21 项通过。
- 新增 `IllustrationCenterLoreDialogsTest` 2 项，覆盖设定字段解析/非法顺序/空内容校验，以及导演预设数值校验与保存规范化。
- 合并 23 个阶段一及受影响测试类 **115 项全部通过、0 失败/跳过**（单 fork），包含 `VisualDirectorPlannerTest`、会话网关/Runner/运行链路、章节流程、设定集弹窗和便携包回归。

## 3. 本地验证（2026-12-16 17:06）

- 主代码与单元测试编译：`:app:compileDebugKotlin`、`:app:compileDebugUnitTestKotlin` 均成功。
- 定向测试：23 个测试类、**115 项通过，0 失败/错误/跳过**（`-PmoreadTestForks=1 --max-workers=1`）。
- 构建：`:app:assemblePerformance --offline --no-configuration-cache --max-workers=2` → `BUILD SUCCESSFUL in 3m 35s`。
- 静态检查：`git diff --check` 通过（仅既有 CRLF 换行提示，无空白错误）。
- APK：`app/build/outputs/apk/performance/app-performance.apk`，2026-12-16 17:06:04，28,294,395 字节，SHA-256 `13C733E8B7FE747797207AE332DB4B8588DB82AA26D444270AAB343D77830569`；包名 `com.mozhi.reader.novelai`，版本 1.29.0/vc126，APK Signature Scheme v2 验证通过。
- 未跑全量回归；未安装到手机；未做真机或真实服务验证。

## 3.1 真机复验（2026-12-16 17:20）

- 安装：performance APK 于 17:09:39 用 `adb -s 6e2aaa98 install -r` 安装成功（`Success`），应用数据保留；重启后旧书架与原书仍在。
- 通过项：
  - 旧「世界书」入口已消失；顶部 tab 为 `创作 / 图库 / 角色 / 设定集 / 设置`。
  - 视觉设定集：新增本书设定 `Rain`（绿灯、触发词 `rain`、内容 `wetsasphalt`）→ 卡片显示 `本书设定（1）`、顺序 100、来源手动创建；编辑内容为 `wetsasphaltbright` 保存成功；卡片开关停用成功；`am force-stop` 重进后条目、修改内容与开启状态均保留；删除出现二次确认弹窗，确认后恢复空状态，测试数据已清理。
  - 导演预设：`Tag 词组风格` → `自然语言长句风格` 切换后「当前生效」同步变化且「跟随当前生图模型」自动关闭；重新打开跟随开关自动回到 `Tag 词组风格`；`Tag 词组风格` 编辑弹窗字段加载正常，清空名称后「保存」禁用，取消后原预设未变。
- 未通过（阻断）：
  - 「本章智能配图」选 2 镜、未勾选同时准备提示词，点「开始分析」后返回创作页并报 `Provider「生图 API」还没有保存 API Key`。
  - 定位：创作页方案显示 `NovelAI 3 · nai-diffusion-4-5-full`（该方案接口 `https://image.novelai.net`，设置页显示 `API Key · 尚未配置 Key`），而设置页当前生效方案为 `NovelAI 2`（`API Key · 已配置 Key`）。创作页无方案选择控件，点方案「管理」只跳转设置页；在设置页切换 `NovelAI 3` 再切回 `NovelAI 2` 后，创作页仍显示 `NovelAI 3`。因此后续「审核 → 生成 → 采用」无法验证，也未发起真实生图。
- 其他观察：设定集空状态仍含「场景规则」文案；日志未见 `FATAL EXCEPTION`；performance 包不可调试，无法直接核对私有 `worldbooks.json` / `sessions-v1.json` 文件内容，仅能确认旧入口隐藏与书架数据保留。未调用真实生图服务。
- 用户补充反馈（待修）：`NovelAI` 方案以前保存过 API Key，但切换方案后像是消失（显示 `API Key · 尚未配置 Key`）；用户已在 `NovelAI 3` 重新填写 Key 继续核心链路测试。需后续核查方案切换与 Key 别名隔离/迁移逻辑（`image-preset-key-<id>` vs `standalone-image-api-<provider>`），不能把「切换后 Key 丢失」当成用户操作失误。
- 17:24 复核：`NovelAI 2` 已配置 Key；`NovelAI 3` 仍显示 `尚未配置 Key`，而创作页默认方案仍是 `NovelAI 3`，核心链路仍未跑通。

## 3.2 真机核心链路复验（2026-12-16 17:40）

- 修复：`NovelAiIllustrationViewModel.refresh()` 的方案优先级改为「会话绑定方案 → 当前生效 NovelAI 方案 → 当前已选方案 → 列表首项」；创作页切回 `创作` tab 时 `reload()`。新增 `createDefaultsToActiveNovelAiSchemeInsteadOfFirstSavedScheme`。
- 验证：`ChapterIllustrationViewModelTest` **5/5 通过**（单 fork）；未跑全量回归。`:app:assemblePerformance` 成功（3m01s），`git diff --check` 通过。
- APK：2026-12-16 17:32:59，28,294,395 字节，SHA-256 `CF7F7FAEBE644671A858A5E7E7FBF24A1873B93B7AFCB992172186B7D4625625`；17:33:09 以 `adb -s 6e2aaa98 install -r` 覆盖安装成功（`Success`），数据保留。
- 通过：创作页显示 `NovelAI 2 · nai-diffusion-4-5-full`；设置页显示 `当前方案 · NovelAI 2`、`API Key · 已配置 Key`。
- 核心链路：本书第 2 章选 2 镜并勾选“同时准备提示词，直接进入审核” → 真实文本分析成功，2 镜均待审核 → 全部通过审核 → 真实 NovelAI 生图成功得到 2 张候选图 → 二次确认统一采用 → 两镜均为“已采用 / 正文使用中”。
- 持久化：`am force-stop` 后重启并重进同一书智绘中心，两镜仍为“已采用 / 正文使用中”。日志未见 `FATAL EXCEPTION`。本次真实分析、真实生图和采用均已发生；采用结果保留在测试书第 2 章，未清理。
- 边界：用户已要求停止真机测试；Key 切换消失问题仍未修，本次测试期间 `NovelAI 2` 的 Key 显示正常。

## 4. 阶段一收尾清单

- [x] 修复 UI/资源编译错误，补齐 `controlOptionLabel`、提示词来源文案与设定集分区文案。
- [x] 完成视觉设定集与导演预设页面、编辑弹窗、启停/删除/保存接线，清理旧世界书残留字符串和旧测试。
- [x] 补齐核心逻辑与编辑弹窗测试，合并定向回归 23 类 115 项全绿。
- [x] 删除无引用的旧 `illustration_center_blocker_strings.xml`（中英），保留归属不明的 `illustration_center_warning_strings.xml` 未动。
- [x] 构建并校验性能版 APK，完成 `git diff --check`。
- [x] 安装到手机 `6e2aaa98`（17:09:39，`Success`）；真机确认旧入口消失、设定集增删改/启停/持久化、导演预设切换/编辑通过。
- [x] 修复创作页默认方案选择并在真机确认显示 `NovelAI 2`；完成“整章 → 分析 → 审核 → 生成 → 采用 → 重启持久化”真机链路。
- [ ] 阶段一真机确认后再开始阶段二（ST 导入适配）；阶段三（阅读提取设定、生成前确认弹窗）尚未动工。

## 5. 已知问题 / 风险

- **待修（2026-12-16 17:40）**：用户反馈的“以前保存的 Key 在切换方案后像消失”仍未修复；需核查 `ImageApiSettingsStore` 方案切换、`apiKeyAlias` 隔离和旧 Key 迁移，并明确每方案独立 Key 或迁移策略。
- 真机已完成阶段一核心链路（见 §3.2），真实文本分析与生图已成功；但生成质量、长期后台、失败重试和其他供应商仍未验证。
- 旧 `worldbooks.json` / `sessions-v1.json` 静置保留；用户看不到旧数据，无法自动迁移（用户已确认），接手者不要误删。
- `DirectorPresetStore` 首次读取会自动写入内置预设；内置预设不可删除、可覆盖编辑（若产品要求“恢复内置”，待确认）。
- prefill 以尾条 `ChatMessage(ASSISTANT)` 发送，部分端点拒绝时回退为“去掉尾条 + 本地拼接”；回退分支要用 fake/真实端点验证。
- `LoreMatcher` 正则只限制长度（≤200）不做 ReDoS 防护，输入窗口 ≤400 字；如要做更严校验待确认。
- 阶段一确认弹窗（阶段三）尚未实现，所以现流程仍是「审核冻结后生成」，不会提前弹确认；符合用户确认的方案。
- 工作树同时包含上一轮 dev 的大量未提交改动与本次改动；**禁止 `git reset --hard` / `git clean` / 自动提交**；用户未要求提交。
- 构建/测试环境：用 `scripts/gradle.ps1` / `scripts/test.ps1`；`JAVA_HOME=C:\Users\ze233\.gradle\jdks\jetbrains_s_r_o_-21-amd64-windows.2`、`ANDROID_HOME=D:\Android\Sdk`、`GRADLE_USER_HOME=C:\gradle-home`；Gradle 必须串行，共用 `Local\MoReadNaiValidation` 互斥锁；离线参数 `--offline --no-configuration-cache --max-workers=2`。
- `ChapterIllustrationViewModelTest` 在并行压力下曾出现 10 秒等待超时；当前单 fork 定向回归通过，未放宽断言或超时。
- 安全/隐私：KeyNest 提供的第三方中转 API Key 只通过 UI 粘贴进应用，未写入任何仓库文档/日志；诊断/文档禁止记录 Key 与正文原文。
- 许可证：智绘姬 `Aladdin Free Public License`、智库未声明开源许可，参考只限功能设计，不复制代码/预设文本。

## 6. 分阶段后续计划（给接手者）

1. **阶段一收尾**：真机已跑通第 2 章 2 镜的分析 → 审核 → 生成 → 采用 → 重启持久化；下一步先单独修复 Key 切换消失问题，或进入阶段二 ST 导入适配（用户要求停止本轮真机测试）。
2. **真机确认后才进入阶段二**：`StWorldbookImporter`（V2/V3 entries 对象/数组、字段映射、HTML/脚本清洗、宏检测与替换剔除、蓝灯置顶预览、作用域、可选 AI 视觉提纯）；`StPresetImporter`（prompt_order 过滤 marker、参数提取、可编辑保存）；合成夹具测试，不引入真实预设正文。
3. **阶段三**：阅读页长按菜单 + 章节菜单「提取视觉设定」→ 结构化表单 → 入 BOOK 设定；生图前 `GenerateConfirmDialog`（预设快切、命中 Chip、正负词可编辑、重新润色、skipGenerateConfirm 设置）。
4. 每阶段更新 `PROGRESS.md` / `docs/AGENT_HANDOFF.md` / 工作日志；提交与否等主人明确指令。

**待确认项**：无新的产品决策；§1 的 5 项已确认。若在修 UI 时发现产品语义分歧（例如是否需要在设定集 tab 同时编辑内置导演预设），先问主人，不要自行扩面。
