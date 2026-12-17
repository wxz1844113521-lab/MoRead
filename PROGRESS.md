# MoRead NovelAI 重构进度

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
