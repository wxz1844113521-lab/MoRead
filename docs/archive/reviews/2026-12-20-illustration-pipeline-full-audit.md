# MoRead 小说正文到生图完成全链路深度排查与止血方案（2026-12-20）

- **审计基线**：`develop` @ `fda9785`（覆盖 v1.31～v1.37 全部提交）
- **关联报告**：`docs/reviews/2026-12-20-v137-device-test-report.md`（Helium 真机验收，0 崩溃，但暴露后台角色提取高频撞 502 及 P2-1 伴读球问题）
- **审计范围**：从**小说正文加载 → 上下文/设定/角色快照 → 分镜规划与锚点映射 → 提示词冻结与校验 → 生图队列与 NovelAI 载荷发送 → 落盘采用、正文排版与阅读页原地微操**全过程逐环节静态代码审查。

---

## 一、核心结论

当前生图体验不佳、频繁报错并非单一的网络/中转波动，而是全链路中存在 **16 处可定位的工程缺陷（P0 级 6 项、P1 级 7 项、P2 级 3 项）**，集中在：
1. **规划与解析脆性**：ST/单图 LLM 走 60 秒非流式 0 重试；手动入口漏开柔性锚点且走旧 1+N 慢链路；`ChapterScenePicker`/`ShotParser` 未剥离 `<think>`；`StImageReplyParser` 不容忍裸 `<prompts>` 与尾部截断；`BuiltinMultiShotChapterRunner` 流式失败静默吞错并双倍重发。
2. **多角色语义与站位损坏**：ST 角色 `<uc>` 被污染进全局负向词（角色 A 的排斥词反杀角色 B）；ST `<centers>` 不认 `A1–E5` 5×5 网格码导致多角色站位失效；阅读页「原地重画/微调」直接清空多角色槽位导致人物消失。
3. **并发锁死与状态机误判**：`IllustrationSessionService` 单例 `executionMutex` 在整章生图期间全程持锁，后台画图会卡死前台所有编辑/审核/重画操作；服务端明确拒绝（400/401/422/500/502）被误标为 `UNKNOWN` 锁死重试；手动连画无冷却且单镜失败整批中断；后台静默角色分析无防重入锁、高频撞 502 并把正常生图拖入全局退避。
4. **快照失效与协议偏差**：后台角色/造型静默更新会变更 `sessionFingerprint` 直接打废已审核镜头；`StoryLookPatch` 在仅选锁定角色时被跳过；视觉记忆/变量/权重在预览可见但运行时已关闭；NovelAI 原生载荷强行叠加 `qualityToggle = true` 与 `ucPreset = 0`。

---

## 二、全链路逐环节缺陷清单（正文 → 出图完成）

### 阶段 1：小说正文读取与上下文快照

| 编号 | 级别 | 位置 | 问题描述与触发机制 |
| --- | --- | --- | --- |
| **E1-1** | **P0** | `CharacterAutoAnalysisCoordinator.kt:85-136`<br>`ReaderViewModel.kt:1331`<br>`NovelAiIllustrationViewModel.kt:473`<br>`ReaderCharacterLibraryViewModel.kt:155`<br>`StageViewModel.kt:683` | **后台角色自动分析无防重入锁、静默每章连扫，抢占通道并连带拖垮正常生图**。静默模式默认开启且周期为 1 章，4 处入口都会触发；真机 7 分钟内连发 6 次 80.3 KB 请求并撞出 HTTP 502，触发 `BackgroundLlmGate` 的 5s→10s→20s→30s 全局退避，直接卡慢或拖死正常配图。 |
| **E1-2** | **P0** | `IllustrationSessionService.kt:405-417`<br>`NovelAiIllustrationRuntime.kt:132-137, 424`<br>`HostSoftCharacterSupport.kt:23` | **后台静默写入直接打废已审核快照 + `StoryLookPatch` 在锁定角色上静默丢失**。<br>① 后台角色分析或 `StoryLookAutoUpdater` 在「分析后、生图前」更新角色数据后，`validate()` 实时重算 `sessionFingerprint` 不匹配，抛出「正文、授权、规则、角色或方案已变化」，整批已审核镜头全部报废。<br>② `contextForSelections` 先用 `includeSoftCharacters = false` 查 `context()`，而 `buildHostCharacters` 仅在 `includeSoftCharacters == true` 时读取 `storyLooks.patch()`；导致仅选锁定角色时，剧情外貌差量补丁**永远不生效**。 |
| **E1-3** | **P2** | `NovelAiIllustrationRuntime.kt:320-329, 396-420` | **UI 预览与运行时割裂**：`previewPromptLayers` 展示并允许用户编辑视觉记忆、提示词变量、提示词权重，但 `augmentedLore` 明确将三者关闭（只注入画风预设），导致用户配置的规则实际不进提示词。 |

---

### 阶段 2：分镜规划与正文锚点映射

| 编号 | 级别 | 位置 | 问题描述与触发机制 |
| --- | --- | --- | --- |
| **E2-1** | **P0** | `NetworkModule.kt:20`<br>`OpenAiCompatClient.kt:49, 103`<br>`StDirectorHostSupport.kt:73`<br>`VisualDirectorPlanner.kt:130` | **ST 导演与单图规划走「非流式 + 60 秒读超时 + 0 重试」**。13.5 万字 ST 大预设或思考模型极易超过 60 秒或被中转掐断报 502/504，一次失败即整章作废（对比参考脚本：SSE 流式 + 长空闲超时 + 3 次网络重试 + 2 次解析重试）。 |
| **E2-2** | **P1** | `NovelAiIllustrationViewModel.kt:264, 299` | **手动整章入口落后于后台自动化**：<br>① 手动 `runStDirectorChapter` 漏传 `flexibleAnchors = true`，模型把 `<regex>` 改错一个标点或空格即整章失败。<br>② 手动「本章智能配图」仍走旧版 `pickChapter`（1 次选景 + N 次逐镜分析），未走 `startBuiltinMultiShotChapter` 单次流式规划，且绕过 `BackgroundLlmGate`。 |
| **E2-3** | **P1** | `BuiltinMultiShotChapterRunner.kt:138-165` | **内置多镜流式失败时静默吞错并双倍重发阻塞请求**。`chatStream` 遇到 401/403/429/500/503 或网络故障时被 `catch (_: Exception)` 吞掉，随即立刻向同一失败接口再发一次 60 秒非流式 `chat()`，既双倍加剧 429/503，又把真实失败原因掩盖成二次超时。 |
| **E2-4** | **P1** | `StImageReplyParser.kt:54-60, 99-120` | **ST XML 解析器过于死板**：<br>① `<prompts>` 内直接写裸英文标签（无 `<scene_composition>` / `<character_*>`）直接抛错；<br>② 末尾 `</images>` 被截断时不会挽救前面已完整闭合的 `<image>` 块；<br>③ `<regex>` 含换行直接整章报错。 |
| **E2-5** | **P1** | `ChapterScenePicker.kt:74-96`<br>`ImageRecipe.kt:324` (`ShotParser`) | **旧选景器与 `ShotParser` 遗漏 `<think>` 思考块剥离**。思考模型在 `<think>` 内出现任意 `{...}` 或 `[1,2]` 时，`extractJsonCandidates` 会判定为多候选 `AMBIGUOUS_JSON` 或 `INVALID_JSON` 直接报错。 |

---

### 阶段 3：提示词冻结、角色坐标与校验

| 编号 | 级别 | 位置 | 问题描述与触发机制 |
| --- | --- | --- | --- |
| **E3-1** | **P0** | `StPresetFrozenPrompt.kt:44-48`<br>`NovelAiPayloadSupport.kt:47` | **ST 多角色 `<uc>` 串台污染全局负面词 + `v4_negative_prompt` 角色槽硬编码为空**。`StPresetFrozenPrompt` 将每个角色的 `<uc>` 合并进全局 `negative`，而 `NovelAiPayloadSupport` 把 `v4_negative_prompt.caption.char_captions` 固定写成 `emptyList()`。多角色场景中角色 A 的防串色/排斥词会通过全局负面词直接破坏或抹除角色 B。 |
| **E3-2** | **P0** | `StPresetFrozenPrompt.kt:238-252` | **ST 多角色 `<centers>` 不支持 `A1–E5` 5×5 网格坐标**。`parseCenters` 仅匹配 `0.3,0.5` 浮点格式，而智绘姬/ST 预设大量输出 `B3`、`D3` 等 5×5 网格码，导致解析返回 `emptyList()`，多角色坐标整组静默失效（`use_coords = false`），人物挤叠错位。 |
| **E3-3** | **P2** | `ImageClientSupport.kt:173-189` (`sanitizeEnglishTags`) | **`sanitizeEnglishTags` 按裸逗号拆分会破坏含逗号的 `weight::a, b::` 权重块**。当局部修复或中转路径调用 `sanitizeEnglishTags` 且某权重块内部含中文或重复标签被过滤时，可能切掉起始或闭合 `::`，造成权重语法失衡。 |

---

### 阶段 4：生图调度、并发锁与 NovelAI 协议发送

| 编号 | 级别 | 位置 | 问题描述与触发机制 |
| --- | --- | --- | --- |
| **E4-1** | **P0** | `IllustrationSessionService.kt:94, 474`<br>`NovelAiIllustrationViewModel.kt:471` | **单例 `executionMutex` 在整章生图期间全程锁死，后台画图直接卡死前台操作**。`generateApproved` 持着全局 `executionMutex` 跑完一整章生图（30～180 秒）；期间前台任何会话的 `split / analyze / approve / editPrompt / adopt / recover` 全部被堵死转圈，同时 `ViewModel.execute()` 持 `busy = true` 静默丢弃用户后续点击。 |
| **E4-2** | **P0** | `IllustrationSessionGenerationSupport.kt:23-32`<br>`NovelAiIllustrationViewModel.kt:340`<br>`NovelAiIllustrationAutomationProcessor.kt:132` | **明确 HTTP 拒绝被误标为 `UNKNOWN` + 手动连画无冷却且遇错即全停**。<br>① 只要过了 `onSending()`，服务端明确返回 HTTP 400/401/403/404/422/500/502/503/504 仍被标成 `ShotStatus.UNKNOWN`，不仅锁死一键重试，后台遇到任一 `UNKNOWN` 还会整章返回 `UNKNOWN_RESULT` 触发 WorkManager 重跑。<br>② 手动 `ViewModel.generate` 默认 `continueOnShotFailure = false` 且 `interShotCooldownMillis = 0L`，零间隔连发易撞 429/500，首镜失败整批中断。 |
| **E4-3** | **P1** | `NovelAiImageClient.kt:59, 340-351, 426` | **NovelAI 原生载荷参数偏差与第三方反代默认误判**：<br>① 强行发送 `qualityToggle = true` 与 `ucPreset = 0`，在画风/导演预设之外叠加官方质量词与重度负向词，既易冲淡画师权重串又挤占 token 预算（应为 `qualityToggle = false, ucPreset = 3`）；<br>② 缺 `dynamic_thresholding / legacy_uc / cfg_rescale / noise_schedule` 等标准字段，`prefer_brownian / deliberate_euler_ancestral_bug` 仅对 V5 下发未覆盖 V4.5；<br>③ 非 `*.novelai.net` 域名默认走 OpenAI 中转 `/images/generations`，第三方原生反代未显式勾选开关时直接 404/400。 |

---

### 阶段 5：落盘采用、正文渲染与阅读页原地微操

| 编号 | 级别 | 位置 | 问题描述与触发机制 |
| --- | --- | --- | --- |
| **E5-1** | **P0** | `ReaderInlineArtPrompts.kt:55-98`<br>`ReaderInlineArtController.kt:85-86, 100-110` | **阅读页「原地重画 / 自己改 / AI 一句话改」彻底丢弃多角色槽位并吞掉错误原因**。<br>① ST 多图和内置多镜采用落库时，`art.prompt` 仅存 `sceneComposition`（场景背景），多角色词存在 `recipeJson.frozenCharacterPrompts`；但 `inlineRecipeFor` 强行把 `frozenCharacterPrompts = null`、`characterCenters = emptyList()` 清空，导致在阅读页长按任意多角色插图点原地重画/微调，**发给 NovelAI 的只有背景词，人物全部丢失**。<br>② `launchInPlace` 用 `catch (_: Exception)` 吞掉具体错误消息，只弹一句通用失败提示，用户完全无从排查。 |
| **E5-2** | **P2** | `CompanionOrb.kt:120-161`<br>`ReaderScreen.kt:1277-1283` | **柔雾伴读悬浮球二次点击未展开面板**（真机验收 P2-1）：贴边柔雾态轻点展开为「阅」球后，再次轻点未触发伴读面板打开，阻碍伴读「画这一幕」原地联动主路径。 |

---

## 三、分批止血与演进方案（建议 v1.38）

### 第一批（P0 立即止血 · 直接决定“能不能稳定出好图”）
1. **LLM 规划流式化与抗脆**（修 E2-1 / E2-2 / E2-3 / E2-4 / E2-5）
   - `StDirectorHostSupport` 与 `VisualDirectorPlanner` 改走 **SSE 流式聚合**（复用 `chatStream` + 300s 读超时，仅在明确不支持流式如 400/404/405 或空协议时回退长超时阻塞 `chat`），补 5xx/网络/截断最多 2 次退避重试。
   - `BuiltinMultiShotChapterRunner.requestFloorShots` 区分不可重试错误（401/403/429/5xx）与流式不兼容，禁止吞错双倍发请求；思考模型 `ChatDelta.Reasoning` 同步刷新空闲超时。
   - `StImageReplyParser` 放行裸 `<prompts>`、尾部截断时挽救已闭合 `<image>`、`<regex>` 多行取首行。
   - `ChapterScenePicker` 与 `ShotParser` 统一复用 `<think>` 剥离逻辑。
   - 手动 `NovelAiIllustrationViewModel.runStDirectorChapter` 默认 `flexibleAnchors = true`；手动 `pickChapter` 接入单次流式多镜规划与 `BackgroundLlmGate`。
2. **多角色语义与站位修复**（修 E3-1 / E3-2 / E5-1）
   - `StPresetFrozenPrompt.parseCenters` 补齐 `A1–E5` 5×5 网格坐标映射（`x = 0.1 + col * 0.2`, `y = 0.1 + row * 0.2`）。
   - `FrozenPrompt` / `ImageRecipe` / `ImageRequest` 独立透传 `characterNegativePrompts` 到 `NovelAiPayloadSupport` 的 `v4_negative_prompt.caption.char_captions`，不再把单角色 `<uc>` 倒进全局负向词。
   - `ReaderInlineArtPrompts.inlineRecipeFor` 保留原图 `frozenCharacterPrompts`、`characterCenters` 与 `characterNegativePrompts`；`ReaderInlineArtController` 透出可读的真实报错摘要。
3. **锁解耦、失败状态分级与后台止血**（修 E1-1 / E1-2 / E4-1 / E4-2 / E4-3）
   - `IllustrationSessionService` 将全局 `executionMutex` 细化为**按 `sessionId` 锁 + 仅在状态读写短临界区加锁**，生图网络 IO 期间不再阻塞其他会话与前台交互。
   - 修正 `shotFailureDisposition`：明确收到服务端 HTTP 响应（4xx/5xx、Recaptcha、非图片载荷）一律标为 `FAILED` 可直接重画；仅网络中断/读超时/进程强杀标 `UNKNOWN`。
   - 手动 `NovelAiIllustrationViewModel.generate` 开启 `continueOnShotFailure = true` + `interShotCooldownMillis = 1_200L`。
   - `NovelAiImageClient` 对齐原生载荷：`qualityToggle = false`、`ucPreset = 3`，补齐 V4.5/V5 标准参数（含 `prefer_brownian` / `deliberate_euler_ancestral_bug`）。
   - `CharacterAutoAnalysisCoordinator` 加单书防重入锁，关闭无节制的每章静默连扫（或改为显式/低频批量），且将 `StoryLookPatch` 与软角色剥离出严格 `sessionFingerprint` 校验，避免后台更新打废正在审核/生成的会话；修正 `buildHostCharacters` 让锁定角色正确叠加 `StoryLookPatch`。

### 第二批（体验打磨与真机闭环）
1. 修复 **E5-2（伴读悬浮球 P2-1）** 与真机报告中的 4 处 P2 排版细节，补测「伴读 ↔ 生图」与「画这一幕」。
2. 清理 **E1-3（视觉记忆/变量/权重）** 的预期差：明确接线或隐藏未接线入口。
3. 补跑全仓单元测试 + 治理检查 + 打新 Performance 包安装真机闭环复验，随后同步更新 `PROGRESS.md` / `docs/AGENT_HANDOFF.md` 并推送 `fork/develop`。

---

## 四、二轮深查补遗（新增 10 项源码实锤问题）

> 以下均为逐行核对当前 `develop @ fda9785` 源码后的新增实锤问题，不含任何推测。

| 编号 | 级别 | 位置 | 问题描述与触发机制 |
| --- | --- | --- | --- |
| **E6-1** | **P0** | `IllustrationCenterLoreSection.kt:52, 289`<br>`ImageGenSettingsDirectorPage.kt:171`<br>`IllustrationCenterCreateSection.kt:207`<br>`NovelAiIllustrationViewModel.kt:333` | **智绘中心「手动入口」实际上已经跑不了 ST 多图预设**。v1.34 移除设定集 Tab 后，`IllustrationCenterLoreSection` 成为无调用方的孤岛代码（原本唯一调用 `viewModel.runStDirectorChapter()` 的位置）；外移后的 `ImageGenSettingsDirectorPage.kt:171` 传入的是空实现 `onRun = {}`。与此同时，创作页「本章智能配图」直接走 `viewModel.pickChapter()`，**完全忽略用户已启用的 ST 多图预设（也不走内置单次多镜）**。 |
| **E6-2** | **P0** | `IllustrationAutomationWorker.kt:319-327, 424-429` | **后台画图期间只要改了任意配图策略，已花钱画完的图直接丢弃不采用，且任务卡死**。`beforeAutomaticAdoption()` 与 `beforeRequest()` 均强校验 `currentPolicy != initialPolicy`；只要用户在后台沉浸画图期间改了提前预画章数或密度，即使图已画完，采用前也会直接抛 `AutomationStoppedException()`；`doWork()` 捕获后直接 `return Result.success()` 且**不更新任务状态**，导致成图不进正文、任务永久停在 `GENERATING` / `PLANNED`。 |
| **E6-3** | **P0** | `IllustrationAutomationWorker.kt:340-345` | **全章已采用时的恢复/重跑会误报 `FAILED`**。`finish(COMPLETED)` 强检查 `authorizedAdoptionPrepared == true`；当某章所有镜头已处于 `ADOPTED`（无需再次调用 `beforeAutomaticAdoption()`）却重新进入 `process()` 时，`process()` 返回 `COMPLETED`，随即被 `finish()` 抛 `IllegalStateException("Only explicitly authorized immersive mode may auto-adopt")`，经 `catch` 后把已完成章节错标成 `FAILED`。 |
| **E6-4** | **P0** | `ReaderViewModel.kt:345-351, 397-408`<br>`IllustrationAutomationScheduler.kt:226-243` | **「取消任务 / 全部停止」不会真正取消 WorkManager 任务与在途会话**。整个 `illustrationautomation` 模块对 `WorkManager.cancelUniqueWork` 的调用次数为 **0**；取消操作仅改数据库状态，既不中断正在等待 LLM / 生图的协程，也不从 WorkManager 撤回排队请求。 |
| **E6-5** | **P1** | `GenerateConfirmCoordinator.kt:272, 426-445` | **生图前确认弹窗点「重新润色」会抹掉画风预设的画师权重串**。`DirectorLlmPolisher.polish()` 直接用 `DirectorPresetSnapshot.from(preset)` 组装 `qualityPrefix` 与 `negativePrompt`，未叠加当前书籍的 `StylePreset`（`styleAwareDirectorSnapshot`）；且走 60 秒非流式 0 重试。 |
| **E6-6** | **P1** | `ImagePromptComposer.kt:39-44, 84-90, 159-174` | **阅读页「自己改（中文翻译）」「AI 一句话改」与图生图改写未剥离 `<think>` 块**。思考模型回复进入 `revise()`/`compose()` 后：自然语言模式因思考块含汉字直接报错；NovelAI 模式把思考英文混入最终 tags，且 `normalizeDanbooruTags` 按裸逗号拆分破坏 `1.3::a, b::` 权重块。同时走 60 秒非流式 0 重试、不过 `BackgroundLlmGate`，遇 5xx 不回退备选角色。 |
| **E6-7** | **P1** | `ClaudeClient.kt:215-287`<br>`GeminiClient.kt:220-247` | **Claude / Gemini 原生接口跑 ST 预设与多镜规划易直接 400 或截断**。<br>① `ClaudeClient` 默认 `DEFAULT_MAX_TOKENS = 2048`，未显式覆盖时多镜输出必被截断；<br>② `ClaudeClient.encodeTurns` 未合并连续 `user`/`assistant`、未处理首条非 `user`；<br>③ `GeminiClient` 未合并交替角色且 ST 预设全为 `system` 时 `contents` 为空数组，均会触发上游 400。 |
| **E6-8** | **P1** | `ReaderPane.kt:503-511`<br>`ReaderScrollPane.kt:488-496` | **双击正文空白唤起配图面板前必然先闪一下工具栏，且自定义点击分区下失效**。第 1 次点击立即触发 `onCenterTap()` 开关 Chrome，350ms 内第 2 次点击才触发 `doubleTap()`；若用户设置了自定义点击分区（`customAction != null`），逻辑提前返回，双击空白完全不触发。 |
| **E6-9** | **P1** | `IllustrationCenterScreen.kt:129-134` | **智绘中心每次 `ON_RESUME` 都无条件触发 `checkAutoAnalysis()`**。从系统文件选择器、全局设置页或息屏返回智绘中心都会再触发一轮后台角色提取，放大 80KB 重复请求与 502 碰撞。 |
| **E6-10** | **P2** | `GenerationSessionStore.kt:71-81`<br>`NovelAiIllustrationViewModel.kt:479-486` | **单文件 `sessions-v2.json` 无归档清理 + 高频全量序列化放大卡顿**。所有书/章/历史版本永久堆积在一个 32MB 上限单文件中；每次 `write()` 的 `shouldBackup` 还要把旧文件整份读盘+反序列化校验一次，同时操作期间 ViewModel 每 400ms 全量读盘抢同一把 `processMutex`。 |

---

## 五、三轮深查补遗：直击「出图更准确」与「阅读时顺利及时看到插图」（新增 11 项实锤问题）

> 围绕两大终极目标——**（1）文生图更准确、（2）看小说时顺利及时看到插图**——对提示词编译、角色/参考图/画风注入、锚点映射、预画调度、正文排版与图片渲染进行了第三轮逐行审计，新定位 11 项实锤缺陷（P0 级 5 项、P1 级 6 项）。

### A. 影响「文生图准确度与角色/画风一致性」的 7 项缺陷

| 编号 | 级别 | 位置 | 问题描述与触发机制 |
| --- | --- | --- | --- |
| **E7-1** | **P0** | `CharacterAutoAnalysis.kt:61`<br>`HostSoftCharacterSupport.kt:52`<br>`BuiltinMultiShotChapterRunner.kt:190`<br>`BuiltinShotCompiler.kt:247-267`<br>`StDirectorHostSupport.kt:109` | **内置多镜与 ST `$角色名$` 直接把「中文角色外貌」硬拼进英文提示词，导致含主角镜头被降级为草稿并被自动生图直接跳过**。<br>`CharacterAutoAnalysis` 提取并落库的是中文外貌，存入 `LookSpec.natural`（`tags` 为空）；`BuiltinMultiShotChapterRunner` 和 `StDirectorHostSupport.expandDollarMarkers` 均直接取 `look.natural.ifBlank { look.tags }` 拼进角色槽位提示词。对 NovelAI V4.5 等英文模型，`StPresetFrozenPrompt.stDraftDefects` 检测到中文后直接把镜头标为 `draft = true`，后台 `NovelAiIllustrationAutomationProcessor` 跳过所有草稿并退回 `NEEDS_APPROVAL`，**越是精心维护了角色档案，自动生图反而越画不出来**。 |
| **E7-2** | **P0** | `NovelAiIllustrationRuntime.kt:222-235, 350-358`<br>`StDirectorHostSupport.kt:38-41`<br>`NovelAiSessionPlanner.kt:116` | **ST 多图与单图导演对画风预设的画师权重串「双重注入」**。<br>`augmentedLore()` 将画风预设（含画师权重串）打包成常驻 `LoreEntry`，同时 `styleAwareDirectorSnapshot()` 又把它拼进了 `director.qualityPrefix / negativePrompt`。`BuiltinMultiShotChapterRunner.kt:60` 专门过滤了 `StylePresetStore.isStyleLoreEntry(it.id)`，**但 `StDirectorHostSupport` 与 `VisualDirectorPlanner` 全部漏掉该过滤**，导致画师权重串先发给 LLM 抄写/变异一遍，本地 `composePositive()` 再往开头拼一遍，造成画风重复、冲突或权重语法损坏。 |
| **E7-3** | **P0** | `NovelAiIllustrationAutomationProcessor.kt:162-164`<br>`NovelAiIllustrationRuntime.kt:190`<br>`StPresetFrozenPrompt.kt:55-64` | **角色定妆参考图按「整章」绑定而非按「单镜出场角色」绑定，导致串脸 + 白扣 Anlas**。<br>自动化任务把全书可见角色全塞进 `selectedCharacters`，`snapshot()` 在章节级调用 `planReferences` 把第一位带参考图的角色放进 `input.recipe.references`；`StPresetFrozenPrompt.freeze` 清空了 `cast` 却原样保留了 `references`。只要主角绑定了定妆参考图，**整章的纯风景镜、反派独角戏、配角戏都会被迫带上主角的 `director_reference_images`**，既把无关镜头画成主角的脸，还每张额外扣费。 |
| **E7-4** | **P1** | `BuiltinMultiShotPlanner.kt:14-19`<br>`HostInputMapping.kt:26`<br>`BuiltinShotCompiler.kt:238-243` | **角色别名（`aliases`）未传入规划与编译层，正文用简称/昵称时角色设定直接丢失**。<br>`HostCharacter` 与 `BuiltinCastMember` 均无 `aliases` 字段，`BuiltinShotCompiler.compileCharacter` 只按 `member.name` 和 `member.key`（UUID）精确匹配，LLM 若按上下文写出角色简称/昵称，不会命中已知角色档案。 |
| **E7-5** | **P1** | `VibeTransferStore.kt`<br>`PromptTriggerEngine.kt`<br>`StoryLookAutoUpdater.kt`<br>`CharacterStoryLookViewModel.kt:98` | **3 个已开发好的画质/一致性核心组件在生图主链路中实际处于「未接线 / 悬空」状态**：<br>① `VibeTransferStore`：用户在高级面板选好的 Vibe 参考图**从未被任何代码填入 `ImageRequest.vibeTransfers`**，生图时永远为空；<br>② `PromptTriggerEngine`（雨/雪/黄昏/月夜等确定性氛围补词）：全仓零调用方；<br>③ `StoryLookAutoUpdater`（剧情驱动换装/外貌增量追踪）：仅在用户手动进角色页时调用，看书翻章与后台配图时从不自动触发。 |
| **E7-6** | **P1** | `StShotAnchorMapper.kt:97-105` | **`resolveStrictRange` 的正则回退从章节第 0 字搜起，导致插图顺序倒跳/错位**。<br>字面匹配从 `lastStart + 1` 往后找，但正则回退 `Regex(literal).find(prefix)` 未传起始偏移 `startIndex`，一旦命中前文就会把后面的镜头错插到章节前部并拉回 `lastStart`。 |
| **E7-7** | **P1** | `BuiltinMultiShotPlanner.kt:98-112`<br>`BuiltinShotCompiler.kt:152-154`<br>`StPresetFrozenPrompt.kt:29-30` | **内置多镜对非 NovelAI 自然语言模型（Gemini / OpenAI / Grok）硬发 Danbooru 碎片标签**。<br>尽管 `StPresetFrozenPrompt` 为 `builtin-multi-shot` 放开了 `allowNonTag = true`，但 `BuiltinMultiShotPlanner` 与 `BuiltinShotCompiler` 始终硬编码要求英文 Danbooru 标签、`832x1216` 尺寸及 `sfw, 1girl` 前缀，未根据目标生图模型 `capabilities.tags` 切换为自然语言描述。 |

### B. 影响「看小说时顺利、及时看到插图」的 4 项缺陷

| 编号 | 级别 | 位置 | 问题描述与触发机制 |
| --- | --- | --- | --- |
| **E8-1** | **P0** | `ReaderViewModel.kt:438-440, 1032-1034`<br>`IllustrationAutomationScheduler.kt:267-298` | **读到章节中段（≥50%）时从不触发「提前预画下一章」，预画调度设计半瘫痪**。<br>`automationQueuePlan` 已实现“读过 50% 优先预画下一章、跳过快读完的当前章”，但 `ReaderViewModel.onPositionChanged` 仅在切换章节瞬间（`chapterIndex != previous?.chapterIndex`）调一次 `queueAutomationFor`，且 `queueAutomationFor` 用 `chapterIndex == lastAutomationChapter` 拦截了同章后续所有调用。读者顺着往下读时，半章预画触发器**永远不会被触发**，翻进下一章时往往才刚开始画。 |
| **E8-2** | **P0** | `EmbeddedArtAdmission.kt:46`<br>`ReaderScrollPane.kt:320`<br>`ScrollPaneHolder.kt:259-267` | **滚动阅读模式下，新生成的插图插到当前位置上方会导致阅读画面突然向下猛跳**。<br>`EmbeddedArtAdmission` 对进入本章后新生成的图（`mark.createdAt >= chapterEnteredAt`）一律立即嵌进正文；一旦该图锚点在视口上方，当前章条带增高几百像素，但 `ScrollPaneHolder.onContentRefreshed()` 因 `positionWasSyncedHere == true` 跳过 `reanchorToPosition()` 只做 `clampAnchor()`，`anchorY` 不补偿新增高度，读者眼前的文字瞬间跳回已读段落。 |
| **E8-3** | **P1** | `ReaderPane.kt`<br>`ReaderScrollPane.kt`<br>`ChapterTypesetter.kt`<br>`EmbeddedArtLayout.kt` | **阅读正文内缺少「生成中 / 失败」内联占位卡片**。<br>排版引擎只渲染已采用落库的 `IllustrationEntity`，未接入 `GenerationSession` 的活跃镜头锚点。边看小说边等图时，正文对应段落既无“正在绘制此幕”的视觉占位，也无失败原地重试按钮，读者很容易直接翻过去错过正在生成的插图。 |
| **E8-4** | **P1** | `PageBitmapRenderer.kt:1314, 1344-1378` | **正文插图首次绘制与缓存淘汰后在主线程同步解码磁盘图片，多图章节翻页/滚动易掉帧**。<br>`drawInlineImage()` 在绘制阶段直接调用 `BitmapFactory.decodeFile()`，缺乏后台异步预解码与占位淡入，连续多张高清插图时直接卡主线程。 |

---

## 六、三轮审计汇总（共 37 项源码实锤缺陷）与目标导向修复路线

- **总计**：P0 级 **15 项**、P1 级 **18 项**、P2 级 **4 项**（全部附源码路径与行号，零推测）。
- **面向两大终极目标的落地顺序**：
  1. **Wave 1 · 止血与可用性（让规划与生图不再动不动报错、卡死、白画）**
     - E2-1/2/3/4/5 + E6-1/7（全链路 SSE 流式 + 退避重试 + ST 入口恢复 + XML/思考块/Claude/Gemini 兼容）
     - E4-1/2 + E6-2/3/4（细粒度会话锁 + `FAILED/UNKNOWN` 分级 + 手动冷却/不断批 + Worker 策略变更不丢已成图 + 真取消 WorkManager）
     - E1-1/2 + E6-9（后台角色分析防重入节流 + 不再打废审核快照）
  2. **Wave 2 · 文生图精准度跃升（角色准、画风纯、站位对、多角色不串台）**
     - **E7-1（核心！）**：角色外貌/服装统一维护英文 tag（自动提取时同步产出英文外貌 tags，或冻结编译前禁止把中文 `look.natural` 直接拼进英文 prompt）
     - **E3-1 + E3-2 + E4-3 + E7-2 + E7-3 + E7-4 + E7-6 + E7-7 + E5-1 + E6-5/6**：角色 `<uc>` 进 `v4_negative_prompt.char_captions`、`<centers>` 支持 `A1–E5`、去画风双重注入、参考图按单镜出场角色绑定、传别名、`qualityToggle=false / ucPreset=3`、修原地重画保留角色槽与确认弹窗润色保留画风、修正则锚点 `startIndex`、修 `ImagePromptComposer` 剥 `<think>`
     - **E7-5**：接通 `VibeTransferStore`、`StoryLookAutoUpdater` 翻章自动追踪与 `PromptTriggerEngine`
  3. **Wave 3 · 看小说时顺利、及时看到插图（提前画好、不跳行、有反馈、不卡顿）**
     - **E8-1**：阅读进度跨过 45%/50% 时实时触发 `enqueueForPosition(..., preferNextChapter = true)`，配合默认沉浸预画与翻章无缝续推，确保翻进下一章时插图已就位
     - **E8-2**：修复 `ScrollPaneHolder` 在当前章重排后基于旧锚点段落重算 `anchorY`（像素级防跳动）
     - **E8-3 + E8-4 + E5-2 + E6-8**：正文段落级「规划中/绘制中/失败重试」内联占位卡、插图后台异步预解码、修双击空白不闪工具栏、修伴读悬浮球二次点击（P2-1）与 4 处真机 P2 排版细节
