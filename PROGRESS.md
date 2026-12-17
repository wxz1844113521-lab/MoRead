# MoRead NovelAI 重构进度

## 2026-12-17 22:25 · 真机测试问题修复 + 角色主配角 AI 自动划分（已构建并安装新性能包）

- **问题 1（高）异步状态文案污染提示词**：新增 `AsyncStatusReplyGuard`，拦截「请求已进入后台并发处理 / 请稍后重新发送」等排队状态文案；接入 `VisualDirectorPlanner.analyze`、`freezeDirectedPrompt`（含英文重写结果过滤，绝不进入 draft）、`DirectorLlmPolisher.polish`、`NovelAiIllustrationRuntime.startStDirectorChapter` 与 `StPresetFrozenPrompt.validateStFields`。命中时直接报错提示切换同步直出模型，不再把状态文案冻结成导演预设提示词。
- **问题 2（高）蒙版编辑器超屏**：`MaskEditorDialog` 改为 92% 屏高固定底部布局：标题/说明固定顶部，中间参数+画布+笔刷+强度可滚动，底部「撤销/清空/全选」与「关闭/保存」固定可见。
- **问题 3（中）审核汇总矛盾**：`ReviewStage` 顶部计数改为按卡片状态统计（待审核=`NEEDS_REVIEW`；已通过含 `REVIEWED/CANDIDATE/ADOPTED`；已采用分支同步），不再出现「待审核 0」但卡片待审核。
- **问题 4（中）生图前确认弹窗**：高度提到 90% 屏高、内容区 `weight(1f)` 可滚动；提示词预览移到导演预设之后优先可见，输入框不再被压扁；标题改为「视觉设定（已选 x / 共 y 条）」，未命中可选条目文案由「补选」改为「未命中·可选」。
- **问题 5/6（中）镜头详情与提示词编辑**：`iv2_review_confirm` 缩短为「确认审核 / Review & confirm」避免折行裁字；`editPrompt` 前用 `normalizeEditedTags` 将 `1girl,solo`、中文逗号、多余空白规范为 `, `，校验错误明确给出 `1girl, solo` 格式示例。
- **问题 7（中）章节编号口径**：新增 `ChapterLabel` 从章节自身标题提取「第6章」（兼容前导空格/序章），图库卡片/筛选/详情、角色造型时间线、六层预览统一使用；`ChapterLabelTest` 覆盖 5 种输入。
- **问题 8（中）生效设定计数**：创作页摘要改用当前章节 `state.chapter.lore`（含变量与视觉记忆）统计生效条目，与设置→最终提示词预览「已启用条目 2 条（含变量与视觉记忆）」一致。
- **问题 9（中）自动配图风险提示**：阅读页快捷面板策略摘要在前缀展示「自动配图运行中（N 项待处理）」，明确非手动模式仍有排队任务；本次未取消用户原有 8 项历史任务。
- **低优先级顺手修复**：设置页 NovelAI 方案 chips 改 `FlowRow` 不再截断；镜头详情提示词来源副标题按实际来源类型动态拼接（`PromptSourceSummary`）；伴读悬浮球收起遮出比例由 60% 降至 42%（露出约 58%）。**未改**：全局暖色主题选中态统一（涉及全局 theme，低优先级留待设计确认）、图库单候选留白。
- **角色主/配角 AI 自动划分**：新增 `core.characteranalysis.CharacterRole(PROTAGONIST/SUPPORTING)`，分类结果存 `CharacterAnalysisDocument.characterRoles`（JSON 文件默认空字段，兼容旧数据，不改 Room 表结构/不升 DB 版本）；`NovelAiCharacterAnalyzer` 同一次 CHEAP 模型调用返回 `suggestions + roles`，`parseCharacterAnalysis/parseCharacterRoles` 容错解析 key/name 与中文标签；`CharacterAutoAnalysisCoordinator.analyzeBatches` 自动合并角色，新增 `classifyRoles(bookId, chapterIndex)` 仅刷新角色不产生建议；`ReaderCharacterLibraryViewModel` 新增 `roles/classifyingRoles`，进入角色页且角色非空、尚无分类时自动调用一次，也可点「AI 划分」重划；智绘中心角色页新增「全部/主角/配角」筛选 chips（带数量）与卡片主角/配角徽标，中英文案齐备。
- **验证**：`py -3 scripts/check_governance.py` PASS（1778 源码文件）；定向回归 `CharacterAutoAnalysisCoordinatorTest`（含新增角色解析/自动持久化 2 项）、`IllustrationPromptDraftRecoveryTest`（新增状态拦截/重写过滤/逗号规范化 3 项）、`GenerateConfirmCoordinatorTest`、`GenerateConfirmDialogTest`、`IllustrationCenterShotDetailAuditTest`、`IllustrationCenterViewModelTest`、`ReaderCharacterLibraryTest`、`MaskCanvasModelTest`、`ChapterLabelTest`、`HardcodedTextRatchetTest` 全部通过（首轮 50 项仅旧摘要文案断言 1 项失败，已更新断言后复跑通过）。
- **性能包与安装**：`:app:assemblePerformance` BUILD SUCCESSFUL（4m46s）；`app/build/outputs/apk/performance/app-performance.apk`，2026-12-17 22:22:10，**28,890,591 字节**，SHA-256 `975E48EEC8B47A8BE21C164A1B36D34312371859C7CEEECE3C11265CAE21AAB5`；`adb install -r` 真机 `6e2aaa98` 成功（数据保留，lastUpdateTime 22:22:31，versionName 1.29.0/vc126）；未启动 App、未发起任何付费/文本/生图请求。
- 主提交：`bd269d6`（前序 `071b8b6`、`76eeaae`、`e57c045`）。

## 2026-12-17 20:52 · 整合 h/i/j/k 四个 sprint 并构建真机性能包

- **整合**：`feature/novelai-worldbook-rebuild` 基于 `54b2a54` 依次 `--no-ff` 合并 `sprint/h-advanced-art`（自适应画幅蒙版编辑与 NovelAI Vibe Transfer）、`sprint/i-export-v2`（便携配置恢复与 EPUB 导出格式/体积预估/扉页开关）、`sprint/j-quality-zero`（i18n 提取与超限文件清零）、`sprint/k-stability-e2e`（原子 JSON 持久化、审计日志与离线回归套件），均无文本冲突。
- **合并后修复**：`AtomicFileStore.withFileLock` 补泛型 `<T>`；`BookExportCoordinator` 改用 `core.director.DirectorPresetStore` 与 `ai.lorebook.LoreScope`；`IllustrationCenterAdvancedPanel`/`NovelAiIllustrationViewModel` 的界面中文迁入字符串资源（新增 `nai_host_strings.xml` 中英）；`EpubExportSizeEstimator` 无章节时不计封面；修正 `AtomicFileStoreTest` 损坏 primary 的夹具与 `BookExportCoordinatorTest` 含内嵌图片正文的断言；重生成 `hardcoded-han-baseline.txt`（锁定提取后的下降）。
- **验证**：`py -3 scripts/check_governance.py` PASS（1774 源码文件）；`:app:compileDebugKotlin :app:compileDebugUnitTestKotlin` 通过；合并相关 15 套 **100 项全部通过、0 失败/错误/跳过**（单 fork，覆盖 h/i/j/k 新增测试及 HardcodedTextRatchet/LocalizationResourceParity）。未跑全量回归、未发起真实付费请求、未安装真机。
- **性能包**：`:app:assemblePerformance --offline --no-configuration-cache --max-workers=2` BUILD SUCCESSFUL（3m46s）；`app/build/outputs/apk/performance/app-performance.apk`，2026-12-17 20:51:37，**28,881,891 字节**，SHA-256 `383047FF1552283FCE6A8BD6DBEC1ABD19FAAEDCDD0DB8FF25C4D81727595CAB`；包名 `com.mozhi.reader.novelai`，1.29.0/vc126，APK v2 Android Debug 签名通过（CN=Android Debug），未上传发布。
- 合并后 HEAD：`76eeaae`（含 `e57c045`、`584e7ea`、`56791da`、`af27a8b`、`531bf36`）。

## 2026-12-17 · 酒馆世界书 + 酒馆 LLM 预设融合 · 第三步（渲染期变量联动 + TavernHelper 脚本包只读适配）

- **任务一（世界书正文只读安全变量联动）**：新增 `StLoreTemplateSafeEvaluator`（经 `StPresetTemplateEngine.renderLoreContent(text, readOnlyVars, warnings)` 暴露）与 `StPresetHostPlaceholders`。仅允许 `{@getvar::key@}`、`{{getvar::key}}`、`{@if cond@}...{@/if@}`（复用引擎条件语义，支持嵌套）；`{@setvar::...@}` 一律移除且不修改变量表，追加「视觉设定中的写变量指令不会执行」中文 warning；未定义变量输出空串并 warning，未知指令/`{{...}}` 保留原文并 warning，未闭合 if/多余 `/if`/未闭合标记均记录 warning 且不崩溃；JS/EJS/`<script>` 不执行（保留原文并提示）。预设条目展开 `{{世界书触发}}`、`{{worldInfoBefore}}`/`{{world_info_before}}`、`{{worldInfoAfter}}`/`{{world_info_after}}`（含 setvar 值内展开）与最终兜底 SYSTEM 注入时，均使用当前/最终 `variables` 快照（含 `variableOverrides` 与已执行 setvar）做只读求值。`StPresetPreviewDialog` 继续走 `renderEntries`，自动展示展开后的条目文本与全部 warnings，无需改 UI；补预览弹窗回归测试。
- **任务二（TavernHelper 脚本包只读静态适配）**：新增 `TavernHelperScriptPackage` 只读结构检查器，`StWorldbookImporter` 在非标准 entries 且检测到 `type=script` / `scripts` / `content+info/data/button` 等脚本包特征时进入只读适配：不执行也不反解析 JS/EJS/`<script>`，仅提取内嵌 `entries`/`worldbook`/`lorebook` 条目块（对象或 JSON 字符串）与白名单静态字段（`info`/`description`/`notes`/`rules`/`staticRules`/`visualRules` 等），清洗 HTML/注释/脚本/EJS 标签后产出默认蓝灯 `LoreEntry` 并在 `sourceMetadata` 保留 `tavernHelper*` 来源提示，warnings 明确提示「检测到 TavernHelper 脚本包：仅安全提取了静态规则文本，所有脚本与变量自动更新逻辑不会执行」；仅含脚本且无静态文本时抛出清晰中文 `IllegalArgumentException`（说明为 TavernHelper 脚本包、不含静态世界书条目且不会执行脚本）。现有导入预览弹窗直接展示提取结果、warnings 与错误，无需改 UI/新增 strings.xml 文案。只读核对下载目录 schema：一份为标准 `entries` 世界书对象（保持原路径不变），另一份为顶层 `type=script` 脚本包（`id/name/enabled/type/content/info/button/data`，其中 `content` 为脚本文本、`data` 为空对象）。
- **测试与验证**：`StPresetTemplateEngineTest`(23)、`StPresetDirectorTest`(19)、`StWorldbookImporterTest`(6)、`StPresetImportRouterTest`(9)、`IllustrationCenterLoreDialogsTest`(4)、`NovelAiIllustrationRuntimeTest`(3) 共 64 项全部通过、0 失败/跳过；`:app:compileDebugKotlin :app:compileDebugUnitTestKotlin` BUILD SUCCESSFUL；`git -c core.safecrlf=false diff --check` 退出码 0；治理检查本次新增/修改文件均未超限。未跑全量回归、未提交/推送、未发起真实 LLM/生图请求、未操作真机；所有测试夹具均为最小合成数据，未复制任何真实附件正文。

## 2026-12-17 · 融合收口：占位符补注、方案 Key 切换修复、统一酒馆预设导入

- **任务一（ST 模板边界收口）**：`StPresetTemplateEngine` 移除对原始 `entry.content` 的正则扫描，改为在 `renderTemplate` 实际展开占位符时记录 `usedMerged` / `usedConstant` / `usedTriggered`；按实际缺口分别兜底蓝灯常驻、绿灯触发或 `worldbookTrigger`，仍以独立 SYSTEM 消息置首并追加中文 warning。`{@if@}` 假分支与裸文本不再误判，单侧占位符可补齐另一侧。`IllustrationCenterShotDetail` 新增 `promptSourceTotalCount`，过滤 `promptSources` 已表示的 `LORE_CONSTANT` / `LORE_TRIGGERED` 后再计遗漏 `loreHits`，修复来源卡“共 N 条”重复计数并补充单测。
- **任务二（NovelAI 方案切换 Key 消失）**：根因是 `apiKeyAlias` 切到 `image-preset-key-<id>` 后，一次性迁移只在首次升级时把旧 provider/共享 Key 复制给当时存在的预设，之后新建/漏迁预设在无独立 Key 时不会继承用户此前保存的单 Key，且保存/清除与旧 `standalone-image-api-<provider>` 脱节。修复：`ImageApiSettingsStore` 新增 `image_api_preset_keys_seeded_v1` 标记，`migrateCredentials` 每次执行都迁移共享别名并按未 seeded 预设补齐旧 provider Key（`copyAlias` 不覆盖已单独配置的 Key）；新增 `notePresetKeySeeded` / `saveCredential` / `clearCredential` / `forgetPresetCredential`，清除 Key 后不会再次被旧 Key 复活；设置页创建方案/fetch 模型前及 `AiClientFactory.imageGenerationForRequest` 补充迁移触发；补齐方案切换、历史单 Key 继承、清除不复活与草稿隔离回归测试。
- **任务三（统一「导入酒馆预设」分流）**：新增 `ai/imports/StPresetImportRouter.kt`，按 entries 中带 `role` 的条目数（≥2）与模板特征（`<images>`、`{@setvar/@getvar/@if@}`、`{{世界书触发}}`/`{{正文}}`、`worldInfoBefore/After` 等）识别 ST 多图模板预设，其余 `prompts[]` / `prompt_order` 或普通指令预设按轻量导演预设解析；顶层命名、包装命名与非法 JSON 提示均有处理。设定集折叠区新增统一入口（`st-unified-preset-import`），ST 多图走新增 `StPresetImportReviewDialog`（`st-import-review-route` / `st-import-review-confirm`）确认后保存并启用；轻量预设把识别说明带入既有导演预设编辑弹窗确认后保存并启用，保留原有管理/编辑/预览/运行能力与既有 testTag；新增中英文案与合成夹具单测。
- 验证：`:app:compileDebugKotlin :app:compileDebugUnitTestKotlin` BUILD SUCCESSFUL；14 个受影响测试类 93 项全部通过、0 失败/跳过（StPresetDirector 17 / StPresetTemplateEngine 17 / StPresetImporter 5 / StPresetImportRouter 9 / ImageApiSettingsStore 12 / ImageModelFetchIntent 4 / IllustrationCenterShotDetailAudit 3 / IllustrationCenterLoreDialogs 3 / NovelAiIllustrationRuntime 3 / ImagePromptClientFactory 2 / ImagePromptModelAssignment 4 / ImageRoutingRegression 13 / ImageRoutingIntegration 1）；`git -c core.safecrlf=false diff --check` 退出码 0。未跑全量回归、未提交、未操作真机、未发起真实网络请求。

## 2026-12-17 15:08 · 小痛点修复：删除每日图片上限、角色分析从第 1 章开始

- **删除每日图片上限**：`IllustrationAutomationPolicy` 移除 `dailyImageLimit`；Repository/DAO/Worker 删掉每日额度校验与跨日顺延（`reserveImageUsage` → `recordImageUsage`，删除 `SessionBudgetDeferredException`/`scheduleTaskForNextLocalDay`/`delayUntilNextLocalDay` 及 `IllustrationAutomationNextDayDelayTest`）；Scheduler 去掉 `initialDelay`；`IllustrationSessionService` 删额度顺延分支；`PortableBookConfigurationMapper` 删字段并升 `SCHEMA_VERSION=3`；策略卡、设置摘要、初始化向导、快速面板摘要与中英文案移除入口；数据库 `dailyImageLimit` 列保留写 0 兼容旧安装。
- **角色分析从第 1 章开始**：`CharacterAutoAnalysisCoordinator` 取消 5 章批量与回看偏移（`BATCH=1`，新书从第 1 章开始排队，读完 1 章即分析 1 章；有未审核建议仍暂停、审完自动续跑）；同步设置说明、等待文案与中英文；`ReaderCharacterLibraryViewModel` 状态写入改 `MutableStateFlow.update`，修 `open()` 并发 refresh/checkAnalysis 丢更新导致的 10 秒等待超时。
- 验证：`:app:compileDebugKotlin :app:compileDebugUnitTestKotlin` 通过；定向单测 `CharacterAutoAnalysisCoordinatorTest`(3)、`IllustrationAutomationRepositoryTest`(10)、`IllustrationDensityLimitTest`(2)、`PortableBookConfigurationMapperTest`(2)、`NaiSessionRunnerTest`(9)、`IllustrationAutomationMigrationTest`(1)、`IllustrationAutomationPolicyCardTest`(6)、`ReaderIllustrationQuickPanelTest`(2)、`UiRedesignPreviewTest`(4)、`ReaderCharacterLibraryTest`(11) 全部通过；`py -3 scripts/check_governance.py` 剩余 13 条均为其他并行改动已有的超限文件（本次改动文件无超限）。未构建 APK、未提交。

## 2026-12-17 12:35 · 按评审报告重做智绘/生图 UI（12:55 真机复验通过）

- 用 oil-ui 轻路径按《UI设计问题报告与解决方案》落地整改，详见 `docs/design/ui-review-20261217/整改落地记录.md`：顶部 Tab 改下划线式、阶段条改数字圆点 Stepper（已完成 ✓/当前实心）；详情页全屏化隐藏中心顶栏；选中态统一 `secondaryContainer`；图库详情 2×2 等宽操作（删除红色）、收藏星常显、章节下拉筛选；向导改全高 Dialog（不再 520dp 截断）；设置页去大标题、摘要 2×2、预设单行 chips + 新建、权重/预览/蒙版重排；提示词来源与六层标题去重、指纹截短；查看器系统栏图标切浅色、导出等宽；阅读面板双按钮并排 + 策略卡去嵌套 + 步进器两行布局 + 任务后置；长按菜单 icon 列表行；选字底栏主按钮化；设定集预设行式化 + 六层 2 列卡；角色页视觉记忆按钮归位 + 管理菜单 + 记忆卡 Switch/更多；候选卡放大 142×168。
- 编译：`:app:compileDebugKotlin` 通过；`:app:assemblePerformance` BUILD SUCCESSFUL（12:29:14，28,477,119 字节，SHA-256 `5B8F9603FA21D358DF542CB4474FA58051C892E5E93E26B26D8A412D2C334737`）。
- 单测（单 fork）：QuickPanel/PolicyCard/IllustrationV2Visual/LoreDialogs/Viewer 22 项通过 + ReaderExperienceUiTest 通过 + 新增 UiRedesignPreviewTest 截图 4 张通过；`IllustrationAutomationPolicyCardTest` 因任务区后置给 3 处断言补 `performScrollTo()`。
- 真机 `6e2aaa98` 在 12:17 构建期间掉线；12:39 重连后补做真机复验（截图 `docs/design/ui-review-20261217/shots-after/` a02–a27）：阅读面板、中心下划线 Tab + Stepper、五个阶段、镜头详情全屏、图库详情 2×2 按钮、角色、设定集、设置、向导、选字底栏全部通过。真机发现设置页预设行「＋ 新建」被挤出屏幕，当场改为预设滚动区 `weight(1f)` + 右侧固定 `TextButton`，12:54 重建并复验。
- 最终 APK：`app/build/outputs/apk/performance/app-performance.apk`，12:54:08，28,477,119 字节，SHA-256 `C2B10E05235A5A99FE98044CB76D86495E73E77E0BEFB427E64B2D4DD668FDAC`，已覆盖安装到真机。遗留：选字底栏会遮住页脚页码一部分（未改）。

## 2026-12-17 11:35 · 真机 UI 设计评审：问题报告与整改方案（仅文档，未改代码）

- 在真机 `6e2aaa98`（安装 11:03 APK）上逐页走查智绘中心五大分区（创作五阶段/图库/角色/设定集/设置）、初始化向导、镜头详情、造型/人物弹窗、阅读页正文配图面板、选字模式、插图长按菜单、全屏查看器共 30 个界面状态（31 张截图）；全程未触发真实付费生图/文本分析请求。
- 产出 `docs/design/ui-review-20261217/UI设计问题报告与解决方案.md`（26 项问题：P0 5 / P1 12 / P2 9，含真机截图证据、源码定位、五条设计原则、组件规范、逐文件整改清单与三批实施顺序），证据在 `docs/design/ui-review-20261217/shots/` 与 `uidumps/`，采集脚本 `tools_ui_review.py`。
- 重点结论：一级 tab 选中态几乎不可见而二级阶段条更抢眼（层级倒置）；图库详情操作行溢出把"删除"裁成"删"；向导 520dp 定高截断 chip；提示词来源/六层预览标题重复（"全局规则 · 全局规则""导演预设 · 导演预设："）；全屏查看器状态栏黑字叠黑底；双层五等分导航占 1/5 屏；全宽胶囊按钮与裸文本按钮混用；空态与真实会话状态矛盾；"角色/角色档案/档案"命名不统一。
- 本轮未修改生产代码、未构建、未提交。

## 2026-12-17 11:05 · 第五轮：真机推送测试并修复 5 个实测问题（已重编/安装/复验，未提交）

- 将第四轮 APK 推送安装到 6e2aaa98 真机，用 adb 复测快速面板、设置页、图库、阅读页单击/长按/双击、查看器分享、造型弹窗等；全程未触发真实付费请求。详细记录见 `docs/design/vision-20261217-phone-test-report.md` 第六节。
- 实测通过：快速面板关闭/排序/取消/FlowRow；设置页新卡片流与六层预览；图库筛选/收藏/详情；单击正文插图进查看器（顶/底避让、白色按钮）、分享拉起系统分享面板、长按轻量菜单、双击空白打开快速配图、图注原文摘要、嵌入图收矮无半页空白；造型参考图图库多选/覆盖提示/删除确认。
- 修复 5 个实测问题：
  1. `ReaderScreen.openIllustrationViewer` 只取当前章插图（复验 4/4，原混入别章显示 6/6）。
  2. 新增造型默认起始章改为最后造型下一章（`latest + 2`），不再一打开就撞章红字警告（复验默认 4）。
  3. 已采用/不可分析镜头审核失效文案改为“已采用的插图仍可正常使用”，有 `canAnalyze` 时仍显示“重新分析”。
  4. 图库筛选时头部数量显示“当前 / 总数 张”。
  5. 长按快捷修改保留意图：`ReaderIllustrationRequest.editHint` 经 SavedStateHandle 传递；`NovelAiIllustrationViewModel.accept` 写入补充说明并由 `pendingEditHint` 防 `restoreSelection` 覆盖；中心收到 hint 切创作分区并在会话加载后落到“选段”步骤（`quickEditFocus` + `focusSelectionKey`）。复验「换个表情」落选段且补充说明已填。
- 复测发现未改：旧视觉记忆错误条目不会自动清理；当前章源标题“第2章”与内部第3章错位；正文长按“局部重绘”仅带入意图，真正蒙版重绘仍在智绘中心图库详情。
- 最终 APK：2026-12-17 11:03:06，28,462,547 字节，SHA-256 `6723B02731033479B90E1392E45337F43BC7046F92142D172F160478D17DF54F`，已覆盖安装到真机；`:app:compileDebugKotlin :app:compileDebugUnitTestKotlin` 通过，`:app:assemblePerformance` BUILD SUCCESSFUL（4m1s）。改动未 commit/push。

## 2026-12-17 10:10 · 第四轮整改：去剧透限制 / 取消省电与网络限制 / 设置页重写 / 修 A1–A8 与不顺手项（编译/定向单测/APK 通过，未真机）

- 按用户四条要求 + 「不顺手的地方也要修改」整改，**未提交/推送、未 reset/clean、未做真机测试**（用户起床后自测）；详细说明与逐项对应见 `docs/design/vision-20261217-phone-test-report.md` 第四节。
- **去剧透限制**：`NovelAiIllustrationRuntime` 的 `context()/snapshot()` scope 统一为完整章节 `ReadingScope.upto(chapterIndex, Int.MAX_VALUE)`，删除已读范围相交与“超过已读范围”报错，`networkAllowsAutoAnalysis()` 固定 true；`ReaderCharacterLibraryViewModel.scope()` 去已读进度 intersect；`CharacterAutoAnalysisCoordinator` 删网络阻断；`IllustrationQueue` 用完整章节正文去 `uptoProgress`；`NovelAiIllustrationAutomationProcessor` 删 `PREGENERATE -> WAITING_FOR_READER`；`ImageConsistencyRepository` scope 改完整章节/`WholeBook`。
- **取消省电/Wi-Fi/移动网络限制**：`IllustrationAutomationPolicy` 移除 `wifiOnly/pauseOnLowBattery`；Repository/Entities/Dao 删字段读写并新增 `cancelTask(taskId, now)`；Scheduler 仅 `NetworkType.CONNECTED`；Worker 删 `conditionsMet`/wifi/电池检查；`PortableBookConfigurationMapper` 删字段；`IllustrationCenterSetupWizard` 去掉 Wi-Fi/低电量开关、选项全部 FlowRow 防裁切；`ReaderCharacterLibraryScreen.AnalysisSettingsSection` 删「允许移动网络」。
- **智绘中心设置页 UI 重写**：`IllustrationCenterSettingsSection.kt` 整体重排为统一圆角卡片（标题+副标题 → 智绘阅读摘要 5 格 + 重开向导 → 角色自动分析 → NovelAI 接口预设/连接参数/采样/保存/API Key → 高级创作），`IllustrationCenterAdvancedPanel.kt` 重写为真实六层预览（`runtime.previewPromptLayers(bookId, chapterIndex)`）+ 权重编辑 + 持久化蒙版（保存到 `runtime.maskFile(bookId)`，可清除，512×512 PNG，展开来源/冲突/未解析变量）；`AiMediaGenerationService.generateIllustration` 新增 `maskPath` 并随图生图附 `mask`。
- **明显错误修复**：
  - A1 查看器：顶部 `statusBarsPadding()`，底部 `ImageExportActions` 加 `navigationBarsPadding()` 与 `contentColor=Color.White`，新增「分享」按钮（复制到 `cacheDir/export/` 经 FileProvider ACTION_SEND）。
  - A2/A8 正文插图交互：`ReaderPane`/`ReaderScrollPane` 单击命中 `holder.imageAt(position)` 回调 `onIllustrationClick` 直达全屏查看器；新增 `onBlankDoubleTap`（350ms 双击）打开快速配图面板；长按改为新 `ReaderArtQuickSheet.kt` 轻量菜单（再画一张/换构图/换表情/修改服装/修改画风/局部重绘 chips + 查看大图/查看提示词/定位原文/设为封面 + 分享/保存/导出 + 移除/删除带确认）；EPUB 非插图图片长按仍走 `ReaderEpubImageDialog`（标题改“查看与保存图片”）；`ReaderArtTools` 删除按钮移底部第二行。
  - A3/A7 图库与蒙版重绘：`IllustrationCenterGallerySection.kt` 重写（数量头、提示条、章节/收藏/角色筛选、双列相册卡显示章节与摘要、详情弹窗：设为封面/收藏/局部重绘确认/删除确认）；`IllustrationCenterViewModel` 注入 `AiMediaGenerationService`，新增 `clearGalleryNotice/setGalleryCover/toggleGalleryFavorite/deleteGalleryItem/repaintGalleryItem`（解码 `ImageRecipeCodec.decode(item.recipeJson)`，传原图 + `runtime.maskFile(bookId)` + `redrawStrength=0.55f`，结果入库为新插图）。
  - A5 视觉记忆：`VisionMemoryExtractor` 增加人名合法性过滤（拒“臀肉上还/少女/声音/目光”等误判），traits 按分句拆分每条 ≤42 字（`conciseTraits`），推断条目同样截短；`VisionMemoryViewModel.extractFromRecentChapters` 以 `lastReadChapterIndex` 为锚点向后取 5 章（无进度回退最后章节），文案改“从当前阅读进度附近提取了…”；`IllustrationCenterCharacterSection` 分析卡内新增视觉记忆快捷按钮。
  - A6 页面空白：`EmbeddedArtLayout.kt` 新增 `fitEmbeddedArtBlock(..., available)`（放不下时按剩余高度等比收矮图片，低于 0.22 页高才整块翻页），`ChapterTypesetter` 与 `EpubBoxLayoutBackend` 接入；图注优先 `image.displayName`，否则 `sourceText` 前 18 字 + “…”，再否则角色名/AI 配图。
- **不顺手项**：`ReaderIllustrationQuickPanel` 加关闭按钮、紧凑头/间距、展示方式改 FlowRow、顺序调整为 头部→选段→整章→打开智绘中心→显示开关→展示方式→工作模式卡片；`IllustrationAutomationPolicyCard` 模式/密度 chips + 任务按章节排序 + 单条取消（`automation-task-cancel-<id>`，`ReaderViewModel.cancelIllustrationAutomationTask`）；`IllustrationCenterRulePanel` 去重复空态文案；`IllustrationCenterLoreSection.DirectorPresetCard` 删重复“跟随当前生图模型” chip、预设改 FlowRow；`LookEditDialog` 参考图改为图库缩略图多选（≤3），同起始章覆盖红字警告 + 按钮改“覆盖该章造型”，删除造型二次确认；`IllustrationCenterShotDetail` 提示词来源默认前 2 条 + 展开/收起，审核失效时提供“重新分析”按钮；`BookExportEntry.BookExportDialog` 章节范围显式校验（越界/起始>结束报错不夹值、实时显示当前范围）。
- 验证：`:app:compileDebugKotlin` / `:app:compileDebugUnitTestKotlin` 通过；定向单测第一批 10 类 64 项（含 `ReaderIllustrationQuickPanelTest` 修复后重跑）、第二批 6 类 13 项（同上 1 项修复后单独重跑通过）全部通过；`:app:assemblePerformance --offline --no-configuration-cache --max-workers=2` 成功（6m44s）。
- **最新 APK**：`app/build/outputs/apk/performance/app-performance.apk`，2026-12-17 10:10:07，28,462,547 字节，SHA-256 `E32AB68DCC7AEF323B812CF0C48C36A2DAC41FF4BD9D4C204C4D5CC2FF23AE22`（取代第三批 `73327BEC…`，未安装到手机，起床后自测）。
- 已知边界：蒙版为固定 512×512 方形 PNG，尚未按原图尺寸适配（未真机/付费验证）；图库筛选仅章节/收藏/角色，未单列版本维度；未跑全量单测、未真机。

## 2026-12-17 01:45 · 夜间第三批增量：补齐 02/03/04/06/07 细节（编译/定向单测/APK 通过，未真机）

- 在第二批基础上继续补齐：**02** 造型编辑加入「同框独立提示词标签」「角色参考图资产 ID（最多3个）」、造型时间线支持删除单条；**03** 设置分区新增「高级创作」面板并展示 `PromptRuleEngine.compose` 六层合成最终提示词预览，`PromptWeightStore` 权重标签在 `NovelAiIllustrationRuntime.snapshot` 拼入画风 `style.tags` 真实进生图提示词；**04** 新增 per-book 提示词权重编辑（`files/nai-vision/prompt-weights-v1.json`，NovelAI `(tag:weight)` 语法）+ 8×8 网格蒙版绘制弹窗（保存 64×64 白/黑 PNG 到 `files/nai-vision/masks/`，配合已有 `ImageRequest.mask`/infill 载荷）；**06** `ReaderIllustrationViewer` 底部接入 `ImageExportActions`（保存相册/导出文件/分享）；**07** `VisionMemoryExtractor.extractInferredMemories` 按氛围线索写入 `AI_INFERRED` 条目，`extractFromRecentChapters` 同时入库 `NOVEL_TEXT` 与 `AI_INFERRED`。
- 验证：`:app:compileDebugKotlin` / `:app:compileDebugUnitTestKotlin` 通过；定向单测 `CharacterDnaTest`(7)、`VisionMemoryTest`(7)、`VisionMemoryExtractorTest`(3)、`NovelAiInpaintPayloadTest`(3) 通过；`:app:assemblePerformance` 成功（3m47s）。
- **最新 APK**：`app/build/outputs/apk/performance/app-performance.apk`，2026-12-17 01:44:32，28,413,147 字节，SHA-256 `73327BEC7B45C49A1A3FAB88ABDBE195D335EEFCE94BDE61F0436B6B34A60B70`（取代第二批 `CA16072C…`，未安装到手机，起床后自测）。
- 仍为已知边界：08 便携包完整恢复导入/章节扉页与标题插画/重分章迁移/批量替换/JPEG-PNG 选择与体积预估；06 长按轻量菜单与双击正文空白配图未接手势（轻量动作经插图编辑弹窗与智绘中心可达）；04 蒙版保存后自动送入 infill 的运行链路未自动接、Vibe 参考图选择入口未新增；未跑全量单测、未真机、未提交。

## 2026-12-17 01:35 · 夜间第二批增量：补齐 06/03/02/07/08 缺口（编译/定向单测/APK 通过，未真机）

- 在上一条「第一批」基础上继续按构想补齐，**未提交/推送、未安装真机**；详细说明见 `docs/design/vision-20261217-overnight-progress.md` 第五节。
- **06 阅读页插图交互**：新增 `IllustrationDisplayMode`（自然/沉浸/小型/折叠/全屏/纯文字，偏好存 `reader_illustration_display`），`EmbeddedArt` 支持宽高比例，阅读页插图快速面板可切换展示方式，纯文字时正文不排图；`ReaderArtTools` 新增「设为封面」（`ReaderViewModel.setReaderArtAsCover` → `replaceBookCover`）；`ReaderIllustrationViewer` 接入阅读页（编辑弹窗新增「全屏查看本章插图」，按章内锚点顺序浏览、缩放/平移/切换）。
- **03 规则分层/变量/冲突**：新增 `PromptLayers.kt`（六层枚举、`PromptVariables` 支持 `{{name}}`/`{{name=默认}}`/`{{name:默认}}`、`PromptRuleEngine.compose/detectConflicts/detectLoreConflicts`）、`PromptVariableStore.kt`（`nai-vision/prompt-vars-v1.json`）；`NovelAiIllustrationRuntime.augmentedLore` 对全书有效世界书条目做变量解析并追加指纹；新增 `IllustrationCenterRulePanel`（简易/专家双模式、六层说明、世界书冲突检测、变量编辑保存）接入世界书分区。
- **02 角色 DNA 2.0**：新增 `CharacterDna.kt`（`suggestAliasMerges`/`detectCharacterDnaConflicts`/`lookTimeline`/`lookAtChapter`）；`ReaderCharacterLibraryViewModel` 增 `looks` 状态、`saveLook`（造型时间线按章写入）、`addAlias`（别名合并）、`saveCharacter` 可选 aliases；角色卡片展示别名与「第 N 章起 · 造型 · 参考图数」时间线、「造型」按钮弹窗新增造型、编辑弹窗可填别名；角色区顶部新增「角色 DNA 一致性」卡片（冲突告警 + 一键合并建议）。
- **07 视觉记忆自动提取**：新增 `VisionMemoryExtractor.kt`（离线纯函数：人物外貌句式/场景/物品/世界观词候选，来源 `NOVEL_TEXT`，去重转换）；`VisionMemoryViewModel.extractFromRecentChapters(count=5)` 读最近章节正文→提取→upsert；角色区视觉记忆新增「从章节提取」按钮。
- **08 导出范围**：`BookExportDialog` 新增起始章/结束章输入（留空为全书），`BookDetailScreen/ViewModel` 透传 `chapterRange` 到 `BookExportCoordinator.exportEpub`。
- 新增单测 `CharacterDnaTest`(7)、`VisionMemoryExtractorTest`(3)；定向单测 `CharacterDnaTest`、`VisionMemoryTest`、`VisionMemoryExtractorTest`、`NovelAiInpaintPayloadTest` 全部通过；`:app:compileDebugKotlin`、`:app:compileDebugUnitTestKotlin` 通过。
- 构建：`:app:assemblePerformance --offline --no-configuration-cache --max-workers=2` 成功（3m58s）；APK `app/build/outputs/apk/performance/app-performance.apk`，2026-12-17 01:33:14，28,396,763 字节，SHA-256 `CA16072C5E9FC61E78AFB212567A2661952E9F32469B672503E914E6357DFB96`（未安装到手机，起床后自测）。
- 仍未做（边界见设计记录第五节末）：02 多角色独立提示词/指定插图作参考图/删除单条造型；03 独立画风预设层/章节状态层/单张覆盖层在真实生图的完全接线与逐标签下钻；04 蒙版绘制 UI 与运行时调用入口、Vibe 参考图选择入口、权重编辑 UI；06 长按轻量修改菜单、双击空白配图、查看器保存/分享；07 LLM 推理型 `AI_INFERRED` 提取；08 便携包一键恢复、扉页/章节标题插画、批量替换、JPEG/PNG 选择与体积预估；未跑全量单测、未真机。

## 2026-12-17 01:20 · 夜间推进：按「插画小说」构想落地第一批功能（编译/定向单测/APK 通过，未真机）

- 用户指令：按构想推进、不做真机测试、先基本跑通构想功能，起床后再测。本轮**未提交/推送、未安装真机**；工作树既有未提交改动全部保留（HEAD `c5089f7`，分支 `feature/novelai-worldbook-rebuild`）。
- 详细记录见 `docs/design/vision-20261217-overnight-progress.md`。落地范围：
  - **01 初始化向导**：新增 `IllustrationCenterSetupWizard` + `VisionSetupStore`（`files/nai-vision/setup-v1.json`），每本书首次进智绘中心自动弹出六段式向导（画风/提示词预设+世界书入口/密度/角色一致性/自动化程度+沉浸授权/额度与后台策略），保存策略+导演预设+重新调度任务；设置分区新增「智绘阅读」卡片与「重新配置」按钮。
  - **05 队列修复**：`IllustrationAutomationWorker` 条件不满足时不再写 PAUSED + success，改为 `Result.retry()`；`ReaderViewModel` 保存策略后补 `scheduleBook`；向导保存后也 `scheduleBook`。
  - **07 视觉记忆**：新增 `core/illustration/vision/VisionMemory.kt`（人物/场景/物品/世界四类档案、原文明示/AI 推断/用户补充三来源、参考图路径、章节范围、锁定/启用、私有 JSON 存储 `files/nai-vision/vision-memory-v1.json`）；`NovelAiIllustrationRuntime.augmentedLore` 把命中正文的记忆转成 LoreEntry 注入 lore 快照（进入提示词与来源追踪，指纹追加 `+vision-…`）；`VisionMemoryViewModel` + 中心「角色」分区末尾视觉记忆卡片/编辑弹窗。
  - **03 来源追踪**：`IllustrationCenterShotDetail` 新增「提示词来源」卡片（修复真机发现 B）：类型/来源标签/字段/标签摘要。
  - **04 局部重绘通路**：`ImageRequest.mask` + `NovelAiImageClient` `action=infill` 载荷（mask/image/strength/noise/extra_noise_seed），仅官方端点且要求图生图单参考图；单测 `NovelAiInpaintPayloadTest` 3 项。（蒙版 UI 未做）
  - **08 导出**：`BookExportCoordinator.exportEpub` 新增可选 `chapterRange: IntRange?` 按章范围导出（章节+采用插图同步过滤）。（导出 UI 范围控件未加）
  - **顺带修复**：发现 A 生成页默认勾选竞态（`autoSelected` + effect key 含 `state.busy`）；B10 单镜生成与生成所选改走 `confirmGeneration` 二次确认弹窗。
- 新增单测 `VisionMemoryTest` 7 项 + `NovelAiInpaintPayloadTest` 3 项；定向运行 `VisionMemoryTest`、`NovelAiInpaintPayloadTest`、`IllustrationCenterViewModelTest` 通过（单 fork）。`:app:compileDebugKotlin`、`:app:compileDebugUnitTestKotlin` 通过。
- 构建：`:app:assemblePerformance --offline --no-configuration-cache --max-workers=2` 成功（4m14s）；APK `app/build/outputs/apk/performance/app-performance.apk`，2026-12-17 01:16:52，28,366,095 字节，SHA-256 `3DAABB71774B2D53EC436DB6BFB171BF42F0C78C8877BC555ECD6A2A5221DEFE`。未安装到手机（用户要求起床后自测）。
- 未完成/边界（详见设计记录第四节）：02 造型时间线 UI/别名合并/冲突检测；03 六层规则体系与简易/专家双模式/变量解析/冲突检查；04 蒙版绘制 UI、Vibe、参考图中心入口、权重与参数预设；06 阅读页展示方式/查看器保存分享设封面/长按菜单/双击配图（`ReaderIllustrationViewer` 仍未接入阅读页）；07 AI 自动提取记忆；08 便携包导入恢复/封面扉页/批量替换/格式与体积预估；未跑全量单测、未真机。
- 治理：本轮新增文件均 ≤500 行；`check_governance.py` 在本轮前已有 6 处基线超限，本轮 `IllustrationCenterCreateSection.kt` 526 行（+3），未新增违规文件类别。`git diff --check` 通过。

## 2026-12-17 00:40 · 接手真机验收：审核 → 生成 → 采用 → 重启持久化全链路通过

- 设备 `6e2aaa98` 在线；已装包与本地构建一致：`app/build/outputs/apk/performance/app-performance.apk`，28,298,987 字节，SHA-256 `CB70BF75CCB2DABF7DA0C67988130A7695F9E6D8E74AEBE3FFBCD4A4A8125DD4`，1.29.0/vc126。本轮未改代码、未跑 Gradle 测试或构建、未提交/推送。
- 从上一轮暂停处（镜头 2 详情、2 镜待审核）继续：镜头 2「确认审核这些发送字段」→ 已审核；返回审核页「通过审核」镜头 1 → 待审核 0/已通过 2 → 自动进入「4 生成」。
- **发现 A（小 bug，生成页默认勾选竞态）**：自动进入生成页时显示「生成所选 · 0 镜共 0 张」，两镜均未勾选（勾选框可点、未禁用）。原因：`IllustrationCenterCreateSection` 的 `LaunchedEffect(stage, session?.id)` 在 `approve` 的 `busy=true` 窗口内触发，此时 `uiShots.canGenerate` 全为 false → `selectedShotIds` 被设为空；`busy` 恢复 false 后 key 未变，effect 不重跑。手动逐个勾选后按钮变为「生成所选 · 2 镜共 2 张」。
- **发现 B（UI 缺口，提示词来源不可见）**：智绘中心镜头详情 `IllustrationCenterShotDetail.kt` 未渲染 `shot.promptSources`；`promptSources` 已由 `toIllustrationUi`（IllustrationSessionUiMapper.kt:95）填充，但「冻结提示词来源」区块只在旧 host 页 `IllustrationShotPage.kt:149` 存在，当前流程不可达。真机整个详情页（含滚动到底）无该区块 → 仍无法从 UI 核对常驻设定条目名称/ID 与导演预设来源；与设计稿 §3「实际发送内容·审核展示 director preset、命中蓝灯/绿灯条目」不符。
- **生成**：点「生成所选 · 2 镜共 2 张」**没有二次费用确认弹窗**（旧反馈 B10 仍在），直接进入「正在生成…」、两镜「生成中」、底栏变「暂停后续镜头」；约 10 秒内两镜各成功生成 1 张候选并自动进入「5 采用」。
- **采用**：「统一采用（已选 2）」→ 确认弹窗「将统一采用已选的 2 张候选，替换对应正文引用；失败项保留，不会回滚成功项。」→ 确认 → 两镜「已采用 / 候选 1 / 正文使用中」，按钮变「统一采用（已选 0）」；图库「本书图库」4 张（本次新增 2 张：洞穴幽光人影、暮色云海双人御剑；prompt 带 `masterpiece, best quality, very aesthetic, absurdres` 前缀）。
- **持久化**：`am force-stop` 后重启 → 书架 → 正在阅读 → 第2章 → 生图 → 打开智绘中心 → 仍为两镜「已采用 / 正文使用中」。阅读页翻到下一屏正文显示新采用的镜头 2 图（下方标注「AI 配图」）。logcat 无 FATAL EXCEPTION / ANR。
- 其他观察：阅读页「正文配图」面板的「章节任务」仍列 第 1/4/3/2 章 ·「排队中」（历史遗留，未处理）；图库卡片章标「第 3 章」（chapterIndex+1）与标题「第2章…」不一致属既有显示。
- 证据（截图 + UI 树，未入库）：`app/build/outputs/device-test/20261217-takeover/`。下一步待定：修发现 A（一行级：effect key 增 busy 或 canGenerate 摘要）、补发现 B（中心详情页加「冻结提示词来源」区）、确认生成前二次费用确认是否要加。

## 2026-12-17 · 真机验证导演预设与世界书生效（暂停交接）

- 真机「视觉设定」在新会话前显示 `1 条生效设定 · 导演：Tag 词组风格`；选用 2 镜并勾选直接准备提示词后，AI 拆分成功，生成 2 条待审核镜头。
- 镜头最终正向提示词为逗号分隔英文标签，并以 `masterpiece, best quality, very aesthetic, absurdres` 开头；负向词已由预设内容与模型默认负向词合并。该结果支持当前 Tag 导演预设已影响请求与最终提示词。
- 世界书：视觉设定页显示 1 条生效设定；代码构建路径会将常驻设定作为独立 SYSTEM 消息发送，镜头冻结数据也设计有 loreHits / promptSources。本轮展开镜头 2 详情并连续上滑，查看了正负向词和冻结参数，但设备详情中未出现来源列表。尚不能区分冻结来源列表为空，还是当前安装包界面不含该区；因此无法确认设定标题/正文是否进入本次快照，也不能仅凭画面描述归因世界书语义影响。
- 预设：详情最终正向词可见 masterpiece, best quality, very aesthetic, absurdres 前缀及英文逗号标签；这是当前 Tag 预设影响实际提示词的真机证据。
- 证据边界：前缀/负向合并是本地组装行为，不单独证明 systemPrompt 被模型遵循。此次使用内置 Tag 预设，不是附件中超长且未保存的 LLM 预设；后者本轮没有验证。
- 用户要求暂停真机测试，交由其他 AI 接手。当前手机仍停在镜头 2 详情；会话留有 2 镜待审核，未确认审核、未调用 NovelAI 生图、未采用或修改正文，既有正式插图未变。
- 后续接手建议：先确认当前详情安装包是否支持“提示词来源”展示；若没有，可不重跑分析，先从本地/可导出会话记录核对 FrozenPrompt.promptSources / loreHits。performance 包不可 run-as。若源记录也没有来源，再考虑定向构建测试。无需审核或生图。本轮未跑 Gradle 测试或构建，验证限于真机文本规划与详情页观察。

## 2026-12-16 · FilmMaster 静态视觉设定精简

- 新增独立文件 `FilmMaster_DNA_精简视觉设定集.json`：从用户提供的 TavernHelper 脚本包仅提炼人物稳定外观、正文状态优先级、多人构图和提示词去冲突规则；不包含/执行 JavaScript、DNA 变量更新、动态模板或成人状态模板。正文 353 字符、1 条常驻蓝灯设定。
- 本地 JSON 解析与约束检查通过（1 条、≤4,000 字、无脚本/宏标记）；副本已放入下载目录并推送至 Android `6e2aaa98` 的 `/sdcard/Download/FilmMaster_DNA_精简视觉设定集_MoRead.json`。
- 真机导入预览成功显示「预览世界书导入」、1/1 条及可读正文；停在预览页，未点「导入所选」，应用设定未更改。预览额外提示未知酒馆字段的触发/递归语义不会执行；这是导入器对 ST 包装字段的通用提示。未跑 Gradle 测试或构建，本轮仅验证数据文件和设备预览。
- 后续：如需实际用于生成，再在设定集导入该文件；来源原件与已有手机条目均保留。

## 2026-12-16 · FilmMaster 真机持久化复测

- 继续真机检查时发现设定集页已有 1 条「电影大师 DNA · 精简视觉规则」（来源：酒馆导入），正文与本轮新建的 353 字短版不同，且明确包含年龄/内容分级等既有规则；没有重复导入或覆盖。
- `am force-stop` 重启应用后重新打开同一本书的智绘中心，该条目仍显示为「蓝灯常驻 · 本书」，完整正文可读；验证本次观察到的设定已持久化。未执行分析或生图请求。
- 目前手机上导入的已存条目和新短版 JSON 是两份不同内容；短版仍留在下载目录/设备下载目录，未导入。之后先确认条目来源再操作，避免重复。

## 2026-12-16 · ST 导入故障修复

- 修复 StWorldbookImporter / StPresetImporter 的酒馆宏正则：显式转义右花括号以兼容 Android ICU；删除临时诊断日志，不记录附件正文。
- 新增 Android 仪器回归 StImportAndroidRuntimeTest。真机首轮复现原始 PatternSyntaxException（StWorldbookImporter.kt:24），修复后同一用例在 Android 17 通过；原始两组 JVM *St*ImporterTest 修复前 7 项通过。
- :app:assemblePerformance --offline --no-configuration-cache --max-workers=2 成功；性能包已覆盖安装至真机 6e2aaa98，APK SHA-256 CB70BF75CCB2DABF7DA0C67988130A7695F9E6D8E74AEBE3FFBCD4A4A8125DD4，应用数据保留。
- 实际附件预览结果：FilmMaster_DNA_Manager_V37_TavernHelper.json 是 type=script 的 TavernHelper 脚本包，无顶层或嵌套 entries 世界书结构，预览明确显示“未找到 entries 世界书条目”；未保存。用户称作世界书的文件并非可直接导入的世界书 JSON。
- st_chatu8_test_context_大乘初期—正文文生图.json 的实际导入预览触发既有“可导入提示词超过 12,000 字符，请先在来源中精简”拦截；未保存。原文件哈希 A6DA4DE54286EBB919049E1F5A6B6E83B7DF55C1B69A0C2EF3E55932A4954DD1。禁止自动截断以免静默损坏预设指令。
- 真机预览均未确认/保存；已保留手机既有条目与应用数据。Key 切换消失仍是独立未修问题。本轮未提交、未推送。

## 2026-12-16 · 阶段二 SillyTavern 导入 MVP

- 分支 feature/novelai-worldbook-rebuild，HEAD c5089f7；保留本工作树既有大量未提交改动，本轮未提交、未推送。真机 `6e2aaa98` 已安装当前 performance 包，数据保留。
- 新增 StWorldbookImporter：支持 V2/V3 entries 对象/数组与单键预设包装，映射设定字段并持久保留未知源字段，清洗 HTML 注释/脚本/标签、标记或剔除宏；设定集页提供文件选择、逐条预览、启停选择、全局/本书作用域、宏剔除选项和一次性批量保存。
- 新增 StPresetImporter：支持 prompts 与用户预设 entries 形状，按 prompt_order 重排、过滤关闭项和运行时 marker，提取采样参数与 assistant prefill，将不支持宏显式标记为待编辑文本；预设导入后打开现有编辑弹窗，确认保存为自定义导演预设，不直接执行酒馆聊天语义。
- 新增两组仅含合成数据的导入测试；定向测试 *St*ImporterTest 7 项通过，包含主代码/单测编译；git diff --check 通过。未跑全量测试。
- 附件结构：LLM 预设 98,938 字节、46 条（42 启用/4 关闭），启用文本合计 25,121 字符；世界书 43,541 字节，顶层 `entries` 实际只有 1 条、正文 27,473 字符并含宏。两份手机副本 SHA-256 均与下载原件一致，正文未复制到仓库。临时真实附件单测验证世界书离线解析得到 1 条，清洗后正文 26,676 字符；预设离线解析按预期报超过 12,000 字。临时测试文件已删除。
- 真机：`:app:assemblePerformance --offline --no-configuration-cache --max-workers=2` 成功；APK SHA-256 `E370B02EBB47277868305513FE26EDD1EBDE48A684C877CADE51B6C7C3B785D3`，版本 1.29.0/vc126，`adb install -r` 返回 `Success`。同一世界书副本的设备预览显示红色文本 `gfa`、0/0 条；LLM 预设副本未打开编辑器，页面显示 `dfa`。未确认或保存任何条目；应用既有数据保留，logcat 未见 `FATAL EXCEPTION` 或 ANR。
- 真机复测（20:00 后）：确认 Android 文件选择器可以选中有效的 64 B 合成世界书、43.54 KB 实际世界书、170 B 合成预设和 98.94 KB 实际预设；合成与实际世界书都进入预览后报 `gfa`、0/0 条，合成与实际预设都返回页面报 `dfa`、未打开编辑器。没有点击导入/保存；现有设定数据未变化。测试用合成文件已从手机下载目录移除。问题仍待定位，当前证据只指向设备文件读取/解析/异常呈现路径，尚不能区分具体环节。
- 未解：设备端预览传给解析器的输入与本机原件解析结果不一致，原因待查；预设超长时设备没有显示预期的 12,000 字限制提示。AI 视觉提纯暂缓。
- 下一步：在不记录附件正文的前提下，诊断 `OpenDocument` 返回值、读取字节数、UTF-8 解码结果摘要和异常类型，区分 URI 读取与解析失败；修复后重建 APK 并真机复验。超长预设需精简后再导入。API Key 切换反馈仍待独立排查。

## 2026-12-16 17:40 · 阶段一真机核心链路通过（方案 2 修复后）

- 分支 `feature/novelai-worldbook-rebuild`，HEAD `c5089f7`；本段修复与文档改动仍未提交、未 Git 推送，未执行 reset/clean。真机设备 `6e2aaa98`。
- 修复方案选择阻断：`NovelAiIllustrationViewModel.refresh()` 现按「会话绑定方案 → 当前生效 NovelAI 方案 → 当前已选方案 → 列表首项」选择；创作页切回 `创作` tab 时会 `reload()`。新增 `createDefaultsToActiveNovelAiSchemeInsteadOfFirstSavedScheme` 回归测试。
- 验证：`ChapterIllustrationViewModelTest` **5/5 通过**（单 fork）；未重跑全量回归。`:app:assemblePerformance` 成功（3m01s），`git diff --check` 通过。
- APK：`app/build/outputs/apk/performance/app-performance.apk`，2026-12-16 17:32:59，28,294,395 字节，SHA-256 `CF7F7FAEBE644671A858A5E7E7FBF24A1873B93B7AFCB992172186B7D4625625`；17:33:09 以 `adb -s 6e2aaa98 install -r` 覆盖安装成功（`Success`），应用数据保留。
- 真机核心链路通过：创作页实际显示 `NovelAI 2 · nai-diffusion-4-5-full`；设置页显示 `当前方案 · NovelAI 2`、`API Key · 已配置 Key`。对本书第 2 章选 2 镜并勾选“同时准备提示词，直接进入审核”后，真实文本分析成功，2 镜均进入待审核；全部通过审核后进入生成页，真实发起 NovelAI 生图请求并成功得到 2 张候选图；二次确认统一采用后，2 镜均显示“已采用”“正文使用中”。
- 持久化：`am force-stop` 后重新启动应用，再进入同一本书的智绘中心，2 镜仍显示“已采用”“正文使用中”。日志未见 `FATAL EXCEPTION`。本次真实分析、真实生图和采用均已发生；采用结果保留在测试书第 2 章，未清理。
- 仍未解决：用户反馈的“以前保存的 Key 在切换方案后像消失”仅记录，未修复；本次测试期间 `NovelAI 2` 的 Key 一直显示已配置。
- 测试截图/XML 位于 `app/build/outputs/`（未入库）；用户要求测试到此停止，后续不再操作真机。下一步可阶段二 ST 导入适配，或先单独排查方案切换时的 Key 存储/迁移问题。未跑全量回归、未提交、未推送。

## 2026-12-16 17:20 · 阶段一真机复验（部分通过，核心链路被方案选择阻断）

- 分支 `feature/novelai-worldbook-rebuild`，HEAD `c5089f7`；工作区改动未提交、未推送，未执行 reset/clean。真机设备 `6e2aaa98`，APK 于 17:09:39 用 `adb install -r` 安装成功（`Success`），应用数据保留，旧书架与书籍仍在。
- 真机通过项：旧「世界书」入口消失；智绘中心显示 `创作 / 图库 / 角色 / 设定集 / 设置`；视觉设定集新增 `Rain`（本书、绿灯、触发词 `rain`、内容 `wetsasphalt`）保存成功，编辑为 `wetsasphaltbright` 保存成功，卡片停用开关与重启后持久化均正常，删除有二次确认弹窗（`删除设定？将删除“Rain”，此操作无法撤销。`）且删除后恢复空状态。
- 导演预设通过项：`Tag 词组风格` ↔ `自然语言长句风格` 切换生效；重新打开「跟随当前生图模型」自动回到 `Tag 词组风格`；Tag 预设编辑弹窗字段加载正常，清空名称后「保存」禁用；取消后原预设未变。
- 阻断项：在「本章智能配图」选择 2 镜并开始分析后，回到创作页并出现红色错误 `Provider「生图 API」还没有保存 API Key`。定位：创作页默认取方案列表首个 `NovelAI 3`（`https://image.novelai.net`，`nai-diffusion-4-5-full`，API Key 尚未配置），而设置页当前生效方案为已配置 Key 的 `NovelAI 2`；中心创作页没有切换方案的入口，在设置页来回切换 `NovelAI 2/3` 后创作页仍显示 `NovelAI 3`。因此「分析 → 待审核 → 生成 → 采用」未跑通，也未发起真实生图。
- 其他：日志未见 `FATAL EXCEPTION` 崩溃；performance 包不可调试，无法直接读取私有的 `worldbooks.json` / `sessions-v1.json`，只能确认旧入口隐藏、旧书架数据保留；测试用的 `Rain` 设定已删除清理；测试截图/XML 位于 `app/build/outputs/`（未入库）。
- 用户补充反馈（待修）：`NovelAI` 方案的 API Key 以前保存过，但切换方案后像是消失（设置页回到 `API Key · 尚未配置 Key`）；用户已在 `NovelAI 3` 重新填写 Key 继续测试。此问题与上面「创作页默认使用未配 Key 的首个方案」并存，后续需一并核查方案切换/Key 别名迁移逻辑。
- 复核（17:24）：`NovelAI 2` 显示 `API Key · 已配置 Key`；切到创作页默认使用的 `NovelAI 3` 仍显示 `API Key · 尚未配置 Key`，核心链路仍被阻断。
- 用户另外提供的两份 SillyTavern 文件（智绘姬 LLM 预设、电影大师世界书）已只读评估：格式/体量与当前智绘内置流程不匹配，本轮未导入、未采用。

## 2026-12-16 17:06 · 阶段一收尾（视觉设定集 / LLM 导演预设）

- 分支 `feature/novelai-worldbook-rebuild`，HEAD `c5089f7`；工作区改动均未提交、未推送，原版与其他 worktree 未动。
- 阶段一已完成：旧世界书功能、控件与旧测试下线；新 `LoreEntry/LoreMatcher/LoreRepository`、`DirectorPreset/DirectorPromptBuilder/DirectorPresetStore`、单 prompt 导演管线及中英界面均已接入。旧 `worldbooks.json` / `sessions-v1.json` 静置不读、不删、不迁移。
- 收尾内容包括：补齐设定集页面与编辑弹窗，清理无引用的旧世界书/规则文案，修正 `LoreMatcher` 前导残缺段与 `cleanOutput` 多层包装清洗，并修复 `IllustrationV2VisualTest`、`IllustrationCenterRefillTest` 的夹具。
- 测试：4 个新增核心测试类共 21 项，加设定集编辑弹窗 2 项；合并 23 个定向测试类共 **115 项全部通过、0 失败/跳过**（单 fork）。未跑全量回归。
- 构建：`:app:assemblePerformance` 成功（3m35s）；`git diff --check` 通过。APK：`app/build/outputs/apk/performance/app-performance.apk`，2026-12-16 17:06:04，28,294,395 字节，SHA-256 `13C733E8B7FE747797207AE332DB4B8588DB82AA26D444270AAB343D77830569`，包名 `com.mozhi.reader.novelai`，v2 签名验证通过。
- 未做：未安装到手机、未做真机复验、未调用真实付费文本或生图服务；阶段二/三未开始。
- 下一步：①手机 `6e2aaa98` 已在线，安装新包并验证旧数据静置、设定集增删改/启停、导演预设切换与编辑、选段/整章 → 审核 → 生成 → 采用；②真机确认后再进入阶段二 ST 导入适配；③阶段三阅读提取设定与生成前确认弹窗。

## 2026-12-16 14:50 · NAI 波次

- 2026-12-16 14:50（接手执行 NAI 波次后）；分支 `feature/novelai-worldbook-rebuild`，HEAD `c5089f7`；工作区均为未提交改动，禁止 reset/clean，原版与其他 worktree 不动。
- 目标：M1 阅读体验 → M2 自动配图 → M3 一致性增强 → M4 插画小说成品；仅 NovelAI，不接 ComfyUI。
- 本轮（接手）：先修复上一轮未编译改动的 3 处编译错误（NovelAiSessionPlanner import、IllustrationAutomationScheduler internal 可见性、ChapterPlanDialogTest lambda 签名）与 IllustrationCenterWarningsTest 的 import；随后逐张落实/验证 NAI-01..11：
  - NAI-01 分镜 JSON 合约 + center（对象/数组/缺省 0.5，0–1 校验，中文错误）；夹具重复 tag 修正（blurry→extra fingers），并修 `freezePromptSources` 在无 baseRecipe 时误把字段归因为手动控件的问题。
  - NAI-02 角色分析反馈（上一轮实现；定向测试见下，1 项顺序相关超时待查）。
  - NAI-03 世界书推荐阶段 + 批量确认（上一轮实现，测试通过）。
  - NAI-04 创作页警告折叠（上一轮实现，测试通过）。
  - NAI-05 缺配置不空排队（上一轮实现，测试通过）。
  - NAI-06 文案“打开配图创作”（测试加 zh-rCN qualifier 后通过）。
  - NAI-07 阻断提示 + 去处理按钮（测试补 performScrollTo 后通过）。
  - NAI-08 新增 `docs/design/st-llm-preset-compatibility-20261216.md`：推荐方案 C（短 JSON 合约 + 一次有界英文整理 + 失败草稿可编辑）；不做 ST 预设直接导入。
  - NAI-09 选景解析宽容与诊断（补 2 个测试：围栏/前后文/多 JSON/缺字段/无效编号/诊断不回显原文）。
  - NAI-10 中文提示词整理与可编辑失败草稿（新实现）：`FrozenPrompt.draft`；`freezeWithSingleEnglishRewrite` 英文失败最多整理一次；失败保留中文原文草稿、审核/生成仍被英文校验拦截；编辑为英文后清 draft 并可审核生成；草稿随会话 JSON 持久化、配置/正文变化即失效；UI 提示 + `canReview=false`；新增 `IllustrationPromptDraftRecoveryTest` 6 项。
  - NAI-11 世界书卡片清理（新实现）：文件名单行省略、副标题“规则 N 条 · 已/未挂载”、已挂载/未挂载徽标、折叠摘要滤分隔线；新增 `worldbook_badge_*` / `worldbook_card_subtitle` 中英资源与 3 个测试。
- 验证（2026-12-16 14:42，--max-workers=2）：12 个定向测试类 **80 项全过、0 失败**（Planner 16 / Gateway 4 / Runner 10 / Wire 1 / ChapterScenePicker 12 / PromptDraftRecovery 6 / UiMapper 8 / WorldbookScreen 11 / ChapterPlanDialog 3 / CenterWarnings 3 / AutomationAvailability 5 / TaskNavigation 1）。未跑全量回归。`ReaderCharacterLibraryTest` 10/11：`...WhenAutomaticAnalysisIsDisabled` 单跑通过、类内带前序用例超时 10 秒（探针显示 coordinator 正常，卡在 ViewModel checkAnalysis 协程，原因未查清；未删断言、未加超时）。
- APK：`app/build/outputs/apk/performance/app-performance.apk`（2026-12-16 14:49:22，28,304,747 字节，SHA-256 `E678E2DCF3283F40A6B0D46F83361B23A187F7C1DEFCF54A07052000B0B5F97D`）。装机遇阻：手机 `6e2aaa98` 断开（adb devices 为空），尚未安装、未真机复验、未调用真实付费服务。
- 下一步：①手机重连后安装新包并真机复验（审核 → 生成 832×1216 → 采用 → 导出；DeepSeek 下验证一次英文整理或草稿编辑）；②查 `ReaderCharacterLibraryTest` 顺序相关超时；③补 M3/M4 缺口（视觉记忆、图生图/局部重绘、便携包导入恢复）；④功能变化后重建 APK 并更新文档。

## 2026-12-17 13:50 · 智绘/生图 UI 第二轮（收纳与条目管理）落地

- 按《收纳与条目管理方案.md》完成 5 批改造：统一 `FoldSection` 折叠组件；阅读面板自动化配置/任务列表折叠 + 全部取消/展开全部；镜头详情提示词来源、实际发送内容、冻结参数折叠；设置页高级创作拆三折叠 + NovelAI 连接参数折叠；角色页拆「角色/服装/视觉记忆」三段子导航 + 自动分析折叠 + 删除角色/服装 + 造型编辑 + 建议全部通过/忽略 + 记忆分类筛选/多选批量；设定集规则预设折叠 + 预设复制/删除 + 世界书搜索/启用筛选/上移下移/复制/紧凑条目卡；图库管理多选批量 + 角色下拉；历史会话折叠/使用中标识/删除。
- 验证：`:app:compileDebugKotlin` 通过；5 个定向 UI 测试类 23 项全过；`:app:assemblePerformance` 4m09s 成功，APK 13:40:03、28,513,583 字节、SHA-256 `D4898345B8BB1477B96572EF26027DF28570ACB0DF68D80E1F0F1AAEFE6C318C`；已安装真机 `6e2aaa98` 并复验主要页面（证据 `docs/design/ui-review-20261217/shots-after2/`、`uidumps-after2/`，交付记录《收纳与条目管理整改记录.md》）。
- 说明：未在真机实际执行删除类操作（避免改动用户数据），未触发真实付费请求；未新增批量逻辑专项单测；P2 暂缓项与遗留（选字底栏遮页脚）保持原状。

## 2026-12-17 · 酒馆世界书 + 酒馆 LLM 预设融合（第一步）

- ST 多图导演：`StDirectorInput` / `StDirectorVariables` 补充 `constantLoreText` / `triggeredLoreText`，模板引擎新增 `{{worldInfoBefore}}` / `{{world_info_before}}`（蓝灯常驻）与 `{{worldInfoAfter}}` / `{{world_info_after}}`（绿灯触发），保留 `{{世界书触发}}` 兼容；启用条目完全未引用世界书占位符且命中视觉设定非空时，自动在消息列表首位插入独立 SYSTEM 消息并在 warnings 记录兜底提示；命中为空时不插入空消息。
- 镜头详情审计：排查确认 ST 路线 `StPresetFrozenPrompt.freeze` 原先硬编码 `loreHits = emptyList()` 且 `StDirectorSnapshot` 不携带命中，普通路线虽有 `loreHits` 但 `IllustrationShotUi` / UI Mapper 未透传 `directorPresetName` 与 `loreHits`；详情页来源卡仅在 `promptSources` 非空时渲染且默认折叠。现已让 ST/普通两条路线均在 FrozenPrompt 与 UI state 携带生效预设名与蓝灯/绿灯条目，详情页来源卡默认展开并清晰展示预设名与命中明细（中英文资源对齐）。
- 测试：受影响定向测试批次 12 个测试类 93 项全过、0 失败（ST 预设/模板/导演、VisualDirectorPlanner、UiMapper、center 详情审计、Visual、Preview、LoreDialogs、HostVisual）；新增 `IllustrationCenterShotDetailAuditTest`。未跑全量回归，未发起真实 LLM/生图请求。

## 2026-12-17 18:10 · 智绘/生图 UI 第四轮（按截图精简与美化）
- 针对用户 11 张真机截图完成减法式重做：设置页（去掉通栏大按钮/「＋新建」入标题行/紧凑 API Key 行/删绿色全局默认行）、角色页（分析说明去重、立即检查改小号文字按钮、全部通过加费用确认、建议卡紧凑化）、设定集（顶部一行导入、提示词规则扁平双列小格与变量仅专家可见、LLM 导演预设改单选列表+⋮菜单、ST 多图导演卡只留标题行管理入口+小号规划按钮、视觉设定集标题行内导入/添加、条目操作收进⋮并支持展开全文、去蓝灯/绿灯行话）、ST 预设管理弹窗（平铺条目行、清洗预览去 entry_id 与注释符、操作进⋮、底部 ActionRow 收紧）、渲染预览弹窗（只列启用非空条目、关闭条目计数、柔和警告条、条目默认 3 行可展开）、选段页（本章智能配图缩为标题行小按钮、补充要求输入框收紧、摘要行去重复“管理 ›”、会话摘要缩短）。
- 验证：`:app:compileDebugKotlin` 通过（补 `HorizontalDivider` import）；5 个定向 UI 测试类 25 项全过（修正预览警告圆点节点后重跑）；`:app:assemblePerformance` 5m05s 成功，APK 18:07:28、28,594,319 字节、SHA-256 `B7C55B11930EF915DAEB00EB81A333D421FA631D8381F13ACF5189938C509135`。
- 真机复验未执行：构建后 adb 设备离线（`adb devices` 为空，重启 server/reconnect 无效）；已备 `tools_ui_after3.py`。未同步 values-en，未新增专项单测，未触发真实付费请求。交付记录《第四轮UI精简美化整改记录.md》。

## 2026-12-17 19:00 · 第四轮 UI 真机安装与功能测试
- 真机重新上线后安装 18:07 包逐页走查：选段页/去审核深链/全部通过确认框（取消，未触发费用）/设定集折叠与展开/LLM 导演单选列表/ST 多图导演卡/ST 预设管理弹窗及条目 ⋮ 菜单与编辑展开/渲染预览/设置页与重新配置向导均正常，logcat 无 FATAL。
- 测试发现 ST 条目清洗预览失效（原始内容为 `//* ==== *// 【…】` 单行混排），修复 `cleanPreview`：行内移除 `//*`、`*//`、`/*`、`*/` 注释符并清除 3 连以上分隔符；渲染预览去重「已跳过 N 条关闭条目」警告；补单测 `cleanPreviewStripsCommentMarkersAndSeparatorLines`（IllustrationCenterLoreDialogsTest 通过）。
- 最终 APK：`app/build/outputs/apk/performance/app-performance.apk`，18:56:43，28,657,087 字节，SHA-256 `C9D42F0CED45729BA4D436ADCD1D14413D9DD457906463C54DF5B454D9E4F3C2`，已安装真机 `6e2aaa98` 并复验 ST 预览清洗与预览弹窗。证据 `docs/design/ui-review-20261217/shots-after3/`、`uidumps-after3/`；记录《第四轮UI精简美化整改记录.md》第 6 节。
- 未覆盖：未执行任何删除/保存/生成/分析写操作或付费请求；世界书条目为空未测条目菜单；图库未截图复核。
