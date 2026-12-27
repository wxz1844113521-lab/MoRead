# MoRead AI 交接文档

## 当前快照（2026-12-27 · `feature/pixiv-companion` 合入 `main` + 三轮深度 Review 修复全绿）

- **主分支与远端**：`main`（合并提交 `758de42` → 文案外置与基线 Mock 修复 `aa74832` → 本次交接同步 `[skip ci]`）跟踪 `fork/main`（`wxz1844113521-lab/MoRead`）；原上游 `ovo066/MoRead` 为 `upstream` 且推送锁定 `DISABLED`，严禁推送。零 Room 表结构/版本变更。
- **合并范围与残留剥离**：基于 `80775a6` 以 `--no-ff` 合入 `feature/pixiv-companion`（源提交 `4606dde`），已彻底剥离实验共存隔离提交 `5d95ed9`（`app/build.gradle.kts` 与 `app/src/performance/` 零 `.pixiv` / `-pixiv` / 「墨知 Pixiv / MoRead Pixiv」残留）；与 `main` 最新世界书分组/导入/递归触发改动（`4d41cdd..80775a6`）零文件冲突、零符号冲突。未触碰主目录 `feature/st-preset-quick-controls`。
- **三轮深度 Review 修复汇总**：
  1. **第一轮（全仓 `ImageApiProvider.PIXIV` 接入与管线一致性）**：
     - `ReaderInlineArtPrompts.requiresTranslation`：跳过 `PIXIV` 渠道，避免将日文漢字 Pixiv 标签（如 `<pic tags="銀髪, 笑顔, カフェ" />`）误送去英文翻译；
     - `ImageApiSettings.billingSummary`：为 `PIXIV` 返回直连/代理摘要，避免误显 `默认 · 23步`；
     - `ImageGenSettingsViewModelSupport.clearSchemePoolAndReset` / `saveSchemeDraftWithPool`：清除或更新 Pixiv Cookie 时同步清空 `PixivPoolCache` 与 `PixivProxyCookieSync`；
     - `ImageGenSettingsViewModel.newPreset`：新建 Pixiv 方案文案外置为 `R.string.pixiv_preset_created_hint`（中英 53/53 对齐，不新增硬编码中文）。
  2. **第二轮（实验残留、隐私脱敏与兼容性）**：
     - `PersonalConfigPackRepository.collectSecrets` & `PersonalConfigPackCodec.sanitize`：即使勾选 `includeSecrets = true`，也强制剔除 Pixiv 全局与预设别名（复用 `ImageApiSettingsStore.apiKeyAlias` / `presetApiKeyAlias` 单源），确保 `PHPSESSID` 登录 Cookie 绝不写入备份包；
     - `ImageKeyPoolCoordinator.sanitizeThrowable/sanitizeText`：针对 `PIXIV` 复用 `PixivCompanionSettings.scrubCookieSecret`，额外脱敏 `PHPSESSID` 中下划线后的密钥段；
     - `PixivApiTransport.scrubError`：补全 `InvalidKey`、`Unsupported`、`ContentFiltered` 与兜底异常的 Cookie 脱敏。
  3. **第三轮（运行期边界、取消机制与单测门禁）**：
     - `AiError.mapTransportError`、`PixivApiTransport`（`syncProxyCookieBlocking`、`checkProxyConnection`、`checkDirectConnection` 及资料查询）：补齐 `CancellationException` 透传，严禁吞掉协程取消；
     - `PixivCompanionViewModel.checkConnection`：补齐 `try / catch (CancellationException) / finally`，避免取消或异常后按钮卡在「检测中」；
     - `PixivApiTransport.requireValidProxyBase`：校验代理地址协议（仅 `http://` / `https://`），拒绝含账号信息、query 或 fragment 的畸形地址；
     - `PixivImageClient.buildPoolCacheKey`：`FOLLOWED_ARTISTS` 与 `BOOKMARKS` / `DISCOVERY` 统一复用候选池；
     - 新增回归测试 `PixivMergeReviewRegressionTest`（5/5）、`PersonalConfigPackTest`（+2 用例覆盖 `PHPSESSID` 脱敏与旧备份兼容），并补齐 `ChapterNsfwAndHighFidelityPipelineTest` 既有基线 `wardrobeOutfitPrompt` mock stub。
- **云端验收与本地门禁（100% 全绿）**：
  - 本地门禁：`python scripts/check_governance.py` → `PASS: _wt_main_pixiv_merge governance (2184 source files)`（0 违规；`strings_pixiv_companion.xml` 中英 **53/53** 对齐；零冲突标记；零硬编码中文新增）。
  - 云端首轮 `#52128832192`（`758de42`）：216/218 通过（发现 `ImageGenSettingsViewModel.kt` 1 条硬编码棘轮与 `ChapterNsfwAndHighFidelityPipelineTest` 1 个既有 `wardrobeOutfitPrompt` stub 缺失），已于 `aa74832` 修复。
  - 云端最终验收 `#52130235796`（`aa74832`，`filtered-tests`，`conclusion=success`）：**31 套件 / 218 测试：218 通过 / 0 失败 / 0 错误 / 0 跳过**：
    - Pixiv 全部套件：`PixivImageClientTest`(9/9)、`PixivMergeReviewRegressionTest`(5/5)、`PixivReviewFixesTest`(7/7)、`PixivSearchPromptAndFallbackTest`(3/3)、`PixivTagQueryPlannerTest`(12/12)；
    - 兼容与安全：`MultiProviderSessionSupportTest`(5/5)、`PersonalConfigPackTest`(9/9)、`ChapterNsfwAndCompositionUpgradeTest`(5/5)、`ChapterNsfwAndHighFidelityPipelineTest`(3/3)、`CrossSchemeRotationIntegrationTest`(4/4)、`ImageKeyPoolCoordinatorTest`(4/4)、`HardcodedTextRatchetTest`(2/2)；
    - 全部 19 个 `*Ui*PreviewTest` 套件 100% 通过。
- **收尾与下一步**：已更新本快照并准备移除临时 worktree `_wt_main_pixiv_merge`（主目录 `MoRead` 保持在 `feature/st-preset-quick-controls` 原状不动）；如主人需要真机体验合并后的 Pixiv 伴读功能，可在 `fork/main` 上触发云端 `apk-only` 构建性能包。

---

## 历史记录

### 快照（2026-12-25 · V141 七路分支合入 + 6 项真机体验/一致性修复全绿已发包）

- **主分支与远端**：`main`（`fork/main` HEAD `73a9d37`；本地 `main` 等价提交 `9be2a9d`，因本机瞬时 443 断连最后 3 文件经 GitHub MCP 推至 `fork/main`，下次本机操作前执行 `git fetch fork main && git reset --hard fork/main` 对齐）跟踪 `fork/main`（`wxz1844113521-lab/MoRead`）；原上游 `ovo066/MoRead` 为 `upstream` 且推送锁定 `DISABLED`，严禁推送。零 Room 表结构/版本变更。
- **合入与修复提交链路**：基于 `d9f506a` 零冲突合入 7 路分支（`105 files changed, +6158 / -685`）→ 编译修复 `e178186` → 单测字符串插值修复 `937a0c0` → 空配方默认 `StyleSpec` 防污染与单测 mock 对齐 `c1f1608` → `CharacterAnchorStore.forContext` 路径构造容错与 2 个单测 Key 池 stub 补齐 `73a9d37`（本地等价 `9be2a9d`）。
  1. `swarm/v141-audit-presets-importer`（`2f8fed3`）：ST 预设解析、角色自动分析安全与 EPUB/TXT 导入器加固 + `V141PresetsAndImporterBugfixTest`。
  2. `swarm/v141-audit-tts-stage`（`b2f32bf`）：云端 TTS、播放守卫、环境声景与舞台/VN 边界修复 + `V141TtsAndStageBugfixTest`。
  3. `swarm/v141-audit-image-channels`（`8955bab`）：非 NAI 生图渠道客户端、`Retry-After` 与预生成队列加固 + `V141ChannelsAndAutomationBugfixTest`。
  4. `swarm/v141-visual-anchor`（`999823a`）：角色定妆参考图锁脸（卡片 + 图库入口，`strings_v141_anchor.xml` 中英 26/26 对齐）+ 2 个测试类。
  5. `swarm/v141-bug-hunt`（`60531b6`）：全链路生图、分镜 NSFW、快捷选单、队列与配置包 Bug 修复 + `V141BugfixRegressionTest`。
  6. `swarm/v141-create-speed-keypool`（`d78bcfb`）：智绘中心「创作」页秒开提速（顶栏与全目录解耦、并行 open、首次 ON_RESUME 防抖、画风预设按 bookId 缓存、`GenerationSessionStore` 快照缓存、`context` 与 `chapter+session` 并行 IO、进程内一次 `recover()`）+ `ImageKeyPoolCoordinator` 异常脱敏保型、401/402/403 冷却可恢复与最老试探、并发许可后二次校验 + `V141CreateTabSpeedAndKeyPoolTest`。
  7. `feat/v141-ux-consistency-redraw`（`16f4f91`）：① 重画硬锁画风前缀（`lockedStylePositive`）+ 双语中文摘要落库（`chinesePromptSummary`）+ 恢复「一句话微调」输入框；② 人物一致性（`BuiltinCharacterDnaSupport` 中文 DNA 自动转译缓存、无歧义简称/别名匹配、流式管线透传真实渠道能力）；③ `ReaderInlineArtController.cancelAll()/cancel(id)` 并接入「停止全部重画与连画」解决取消后 `重画中` 卡死；④ 创作页新增 `CreateTabLiveTaskBanner` 实时联动后台规划/生图进度；⑤ `VnDialogueBox` 顶部渐变带与正文底色分离不遮字；⑥ 舞台阅读 `StageSettings.speakNarrationButtons` 默认仅对话显示小波浪，设置与底部朗读条可切换「仅对话 / 含旁白 / 关闭」+ `strings_v141_ux_fixes.xml` 中英 19/19 对齐 + `V141ConsistencyRedrawAndUxTest`。
- **云端验证与 APK 发布**：
  - **本轮定向回归 + Performance APK（全绿 `success`）**：`run #51779364946`（attempt 2，提交 `73a9d37`，attempt 1 因 Maven Central 对 `org.jetbrains.kotlin.plugin.compose.gradle.plugin:2.4.10` 瞬时 HEAD 失败后 `rerun-failed-jobs` 通过；`updated: 2026-12-25T12:11:00Z`）— **14 套件 / 94 测试：94 通过 / 0 失败 / 0 错误 / 0 跳过**：
    - `V141BugfixRegressionTest`(12/12)、`V141ChannelsAndAutomationBugfixTest`(10/10)、`V141ConsistencyRedrawAndUxTest`(7/7)、`V141CreateTabSpeedAndKeyPoolTest`(7/7)、`V141PresetsAndImporterBugfixTest`(13/13)、`V141TtsAndStageBugfixTest`(11/11)
    - `CharacterAnchorResolverTest`(7/7)、`V141CharacterAnchorUiPreviewTest`(6/6)、`HardcodedTextRatchetTest`(2/2)
    - `ReaderArtInlineEditTest`(6/6)、`ReaderInlineArtControllerTest`(5/5)、`NaiSessionGatewayTest`(4/4)、`StreamingStImageParserAndPipelineTest`(3/3)、`ImageWorkflowRequestContractTest`(1/1)
  - **产物**：`cloud-performance-apk`、`cloud-ui-preview`、`cloud-test-reports`。
  - **最新预览包（`v1.39-preview`）**：`MoRead-v1.39-preview-performance.apk`（**29.04 MB / 30,455,279 字节**，更新于 `2026-12-25T12:10:55Z`，SHA-256 `1b2cbffa67a1351fef93e6971a08b412d602d8f12bbea79e05512b6c92ff25bf`）；下载直链 `https://github.com/wxz1844113521-lab/MoRead/releases/download/v1.39-preview/MoRead-v1.39-preview-performance.apk`。
  - **全量单测摸底留痕**：`run #51770191825`（attempt 2，提交 `937a0c0`）共跑 4,572 个单测（**4,509 通过 / 63 失败 / 20 跳过**）；除本轮已修复的 V141 相关断言外，其余为基线 `d9f506a` 既有无关失败（未由本轮 7 分支引入）：4 个 `wardrobeOutfitPrompt` MockK 缺 stub（由合并前 `c9cadbd` 引入）、`NaiSessionRunnerTest`(6)、`MiniMaxSpeechPerformanceTest`(2)、`OpenAiMediaClientTest`(1)、`ImageRoutingIntegrationTest`(1)、`NovelWorkbenchRepositoryTest`(1)、`Wave1HostAndAutomationTest`(1) 及 ~41 个 Hilt/UI/视觉既有快照测试。
- **本地门禁与清理**：`py -3 scripts/check_governance.py` `PASS: MoRead governance (2144 source files)`（0 违规）；冲突标记 0 残留；7 个已合入的干净临时 worktree 目录已移除（保留本地分支引用备查）。
- **下一步**：① 本机网络恢复后执行 `git fetch fork main && git reset --hard fork/main` 对齐本地 HEAD；② 覆盖安装最新 `v1.39-preview` 性能包做真机验收（创作页秒开与进行中横幅、重画锁画风与一句话微调、人物定妆锁脸、取消重画不卡死、VN 底部渐变不挡字、舞台朗读小波浪默认仅对话）；③ 如需清零历史失败，建议单独开任务补齐 4 个 `wardrobeOutfitPrompt` stub 与 `NaiSessionRunnerTest` 等基线测试。
---

## 历史记录

### 快照（2026-12-25 · NovelAI 4.5 生图质量链路全面修复全绿已发包）

- **主分支与远端**：`main` 为唯一主线并跟踪 `fork/main`（`wxz1844113521-lab/MoRead`）；原上游 `ovo066/MoRead` 为 `upstream` 且推送锁定 `DISABLED`，严禁推送。零 Room 表结构/版本变更。
- **最新关键提交（`fork/main`）**：基线 `77726cc` → NAI 4.5 质量链路修复（A～E 全部实现）`decf5b4` → 编译/导入与测试断言对齐 `239dbc9` → 原始字符串 `$` 转义 `1520a4f` → 空负面词预算放行与 relay 默认参数回退修复 `7064d01`（APK 对应提交）→ 本次交接账本同步（`[skip ci]`，经 GitHub REST API 基于 `fork/main` 提交，避开本地并行工作流未推送的 v1.40 分支合并）。
- **云端验证与 APK 发布（全部全绿 `success`）**：
  - Push 触发的编译 + 全量 UI 预览 + 硬编码棘轮：`run #51742095361`（`7064d01`，attempt 2 **全绿 `success`**；attempt 1 因 Maven Central 对 Robolectric 原生库瞬时返回 `HTTP 429` 失败，`rerun-failed-jobs` 后通过；全部单测源码均编译通过，单测筛选按 `changed-and-preview` 规则仅跑 UI 预览与棘轮）。
  - 定向单测回归 + Performance APK 打包发布（`filtered-tests` + `build_apk = true`）：`run #51743480169`（`7064d01a58725cedd78d1b60efbeab853c851c1d`，attempt 1 **全绿 `success`**，`2026-12-25T06:57:42Z` → `07:18:33Z`；**36 套件 / 277 测试：0 失败 / 0 错误 / 2 跳过**）。
  - A～E 测试明细：`NovelAiChannelAndTokenBudgetTest`(9/9)、`StJsonRoleCallAndCharacterTrackTest`(7/7)、`NovelAiStylePresetMigrationTest`(4/4)、`NovelAiImageClientTest`(24/24)、`NovelAiImagePromptBudgetTest`(4/4)、`StPresetWireIntegrationTest`(5/5)，及 `HardcodedTextRatchetTest`(2/2) 和其余 29 个 NAI/ST/画风预设/提示词/配方回归套件全部 0 失败。
  - **最新预览包（`v1.39-preview`）**：tag `v1.39-preview` 指向提交 `7064d01a58725cedd78d1b60efbeab853c851c1d`；资产 `MoRead-v1.39-preview-performance.apk`（**28.91 MB / 30,318,779 字节**，更新于 `2026-12-25T07:18:30Z`，SHA-256 `fbc0fc4297a0761d5d0516fab8caa9ff76c6e61957be835eba227b658220d64b`）；下载直链 `https://github.com/wxz1844113521-lab/MoRead/releases/download/v1.39-preview/MoRead-v1.39-preview-performance.apk`。
- **本轮交付（A～E，全部单测全 mock 零真实外网生图请求）**：
  1. **A 通道能力与 token 护栏**：原生/中转 `capabilities` 如实拆分；中转尽力而为附带 `negative_prompt`/`steps`/`scale`/`sampler`/`seed`/`n_samples` 与 V4/V5 `v4_prompt`/`v4_negative_prompt`（非空才写），`savedAudit.wireFields` 如实记录实际上线纯值；`base ≤390 / 单角色 ≤300` token 预算按优先级自动裁剪并保留画师/核心/高权重词；中转 400 512-token 超限精确重试 1 次收紧预算；`sanitizeEnglishTags` 兜底剥除 JSON 宏残渣。
  2. **B 原生角色分栏与拍平审计**：`perCharacterPrompt=true` 原生保留 `characterPrompts`/`characterCenters`/`characterNegativePrompts`；中转拍平时在 `frozen.warnings` 与 `recipe.evidence` 记录 `characterTrackSupported=false` 拍平 warning，并把人物 UC 并入全局负面词。
  3. **C JSON 角色宏解析**：`expandJsonRoleCalls` 先于 `$角色$` 展开 `${"name":"...",...}$`，支持角色/服装命中、`angle`/`upperBody`/`lowerBody`、未知键与未命中安全剥除 + 中文 warning，畸形宏零引号/花括号/`$` 残渣。
  4. **D「Novel Ai」画风预设**：内置 `builtin-anime-impasto` 改为 NAI 4.5 画师标签 + 短风格 tag + 质量 tag（权重 ≤1.5），负面词改为无 `no ` 的正向排除 tag；仅当存量预设仍为旧默认散文前缀时幂等迁移并保留用户自定义字段。
  5. **E 全 mock 单测**：补齐并更新 6 个测试类，覆盖 A～D 全部主路径与边界。
- **门禁与边界核对**：提交前 `py -3 scripts/check_governance.py` PASS（2111 源码文件 0 违规，新文件 ≤315 行，`ImageConsistencyRepository.kt` 500 行达标）；未新增 `R.string`、中英 XML 键 1:1 对齐；未改 Room；未推 `upstream`；未读取/提交任何 API Key 或 `_moread_phone_diag/` 文件。
- **真机验收建议**：下载上方 `v1.39-preview` 覆盖安装后，重点对比 NovelAI 4.5 中转与官方通道的多角色串色改善、超长提示词自动裁剪不报错、旧「Novel Ai」散文预设自动变为画师标签（自定义画风不受影响）。

---

## 历史记录

### 快照（2026-12-25 · 七大真机体验专项精修全绿已发包）

- **主分支与远端**：`main` 为唯一主线并跟踪 `fork/main`（`wxz1844113521-lab/MoRead`）；原上游 `ovo066/MoRead` 为 `upstream` 且推送锁定 `DISABLED`，严禁推送。
- **最新关键提交（`fork/main`）**：基线 `495faa0` → 七大精修主实现 `417a180` → `StageScreen` 声景参数透传修复 `c6fb80e` → 测试配方序列化修复 `baf0b8a` → 音色库双语外置与改图芯片紧凑化 `dc5b89f` → 硬编码基线收紧 `11e7d0a` → 3 个单测断言/参数对齐 `d6d98fc`（`[skip ci]`，对应最新 APK）→ 本次交接账本同步（`[skip ci]`）。
- **云端验证与 APK 发布（全部全绿 `success`）**：
  - 全量 UI 预览与硬编码棘轮：`run #51710472229`（`11e7d0a`，**11 套件 / 98/98 全过：0 失败 / 0 错误**）：含 `V139PolishUiPreviewTest`(12/12)、`HardcodedTextRatchetTest`(2/2) 及全部既有 `*Ui*PreviewTest`。
  - 定向单测回归 + Performance APK 发布：`run #51714546306`（`d6d98fc`，attempt 1 **全绿 `success`**；**10 套件 / 53/53 全过：0 失败 / 0 错误**）：`MimoFishTtsClientTest`(10/10)、`MoonDockAuditFixesTest`(7/7)、`HardcodedTextRatchetTest`(2/2)、`CharacterCardSplitAndMigrationTest`(6/6)、`SceneWeaveBatch3LogicTest`(4/4)、`ReaderArtInlineEditTest`(6/6)、`ReaderInlineArtControllerTest`(5/5)、`V139PolishLogicTest`(7/7)、`VnScreenPlaybackTest`(1/1)、`VnStageUiTest`(5/5)。
  - **最新预览包（`v1.39-preview`）**：`MoRead-v1.39-preview-performance.apk`（**28.70 MB / 30,098,027 字节**，更新于 `2026-12-25T03:23:16Z`）；下载直链 `https://github.com/wxz1844113521-lab/MoRead/releases/download/v1.39-preview/MoRead-v1.39-preview-performance.apk`。
- **本轮总交付（7 项专项精修，零 Room 表变更）**：
  1. **视觉小说模式**：移除图片单击全屏，恢复左 28%/右翻页与长按/顶栏小图标看大图；底栏重排为 `隐框 · 自动 | 朗读 · 调教 | < >` 并加大安全边距与 ≥40dp 热区；清理左上角多余提示；开启自动+跟读时等待语音播完停顿半拍翻拍，并后台静默预加载后 1～2 句。
  2. **统一环境声景 & MoonDock 四端打通**：协调 `StageSoundController` 与 `TheaterAmbientController` 互斥防双播；剧场补齐人声压低（ducking）与本地音频导入；VN 接入默认柔和声景，正文/听书默认关；四端共享演播风格/音色池/多版调教与语音缓存；正文点句浮条加轻「连读」，单句调教加默认折叠「改读音（仅影响朗读）」；核实 Fish `s3-pro` / `s3-pro-free` / `s2.1-pro` / `s2-pro` 全走自由提示通道并更新提示词。
  3. **独立听书页瘦身**：收小封面与纵向段距，移除演播风格常驻灰说明，将演播风格与环境声景压为紧凑玻璃单行，390×844 下底部 `1.0× / 定时 / 多角色` 三胶囊完整显示无裁切。
  4. **语音朗读设置页重设计**：保持「系统 TTS / AI TTS」简洁双态；云端连接收敛为摘要行点击进 `MoReadBottomSheet` 编辑；声音与剧场偏好排成整洁纸墨单行（原地试听、音色总数、演播风格、环境声景、语速/音量/音调滚轮、缓存清理）。
  5. **音色库批量管理 + 试听升级**：右上角「管理」+ 长按多选，支持全选/反选/批量归类（11 类滚轮）/批量常用/批量删除（确认弹窗）；单活试听即时切换，默认自然中文小说对白，支持当前服务商/全部切换。
  6. **插图体验两项修复**：原地微调改为中文大字编辑优先（老图自动翻译并缓存，英文收起在底部高级折叠栏）；除「换画风」外，`inlineRecipeFor` 严格保留原图画风预设、固定前缀、参数及角色参考图，精简改写提示词提速保画风。
  7. **角色页面 4 处细节**：摘要自动去重；未绑定声线改为「绑声线」文字胶囊直开选择器；老英文摘要优先转中文展示；顶部已有建议条时去掉 `•••` 重复红点。
- **门禁与预览核对**：
  - `py -3 scripts/check_governance.py` PASS（2074 源码文件，0 违规；零 Room 表变更；`strings_v139_polish.xml` 中英 95/95 对齐；`TtsSettingsScreen.kt` 硬编码中文清零，`TtsVoiceLibraryScreen.kt` 41→37）。
  - 12 张 `v139-polish` 亮/暗双主题渲染预览（含 `dc5b89f` 更新后的 `05_inline_art_zh_light/dark.png` 芯片一行对齐）均已逐张目视核对：零截断、零重叠。
- **备注 / 下一步**：
  - `baf0b8a`、`dc5b89f`、`11e7d0a`、`d6d98fc` 及本次快照经 GitHub REST API 直接提交至 `fork/main`；下次本机操作前建议先执行 `git fetch fork main && git reset --hard fork/main` 同步本地 HEAD。
  - 可直接下载覆盖安装 `v1.39-preview` 预览包，真机重点体验：VN 翻页与底栏防误触、瘦身听书页底栏、TTS 新设置页、音色批管、中文原地微调（锁画风）、角色卡去重与绑声线。

---

### 快照（2026-12-25 · 收官轮：紧凑角色名片 + 灵动听书 7 项修复 + SceneWeave 第三批全绿已发包）

- **主分支与远端**：`main` 为唯一主线并跟踪 `fork/main`（`wxz1844113521-lab/MoRead`）；原上游 `ovo066/MoRead` 为 `upstream` 且推送锁定 `DISABLED`，严禁推送。
- **最新关键提交（`fork/main`）**：第二批交接基线 `0f9097c` → 收官轮主实现 `8e1c0a6` → `StageBacklogContent` 冗余导入修复 `56ba1b5` → 单测参数下标/mock/无障碍文案对齐 `69c8a3d`（`[skip ci]`）→ 首版交接同步 `e8c1a62`（`[skip ci]`，对应最新 APK）→ 本次发包账本同步（`[skip ci]`）。
- **云端验证与 APK 发布（全部全绿 `success`）**：
  - 全量 UI 预览与硬编码棘轮：`run #51624675843`（`2026-12-24T16:27:08Z`，**全绿 `success`**；**10 套件，86/86 全过：0 失败 / 0 错误 / 0 跳过**）：含 `SceneWeaveUiPreviewTest`(8/8)、`SceneWeaveBatch2UiPreviewTest`(8/8)、`SceneWeaveBatch3UiPreviewTest`(10/10)、`HardcodedTextRatchetTest`(2/2) 及全部既有 `*Ui*PreviewTest`。
  - 定向单测回归：`run #51627305632`（`2026-12-24T16:43:12Z`，**全绿 `success`**；**10 套件，49/49 全过：0 失败 / 0 错误 / 0 跳过**）：
    - `MoonDockAuditFixesTest` (7/7)
    - `SceneWeaveBatch3LogicTest` (4/4)
    - `AudiobookCastingPersistenceTest` (6/6)
    - `NovelVnScriptTest` (2/2)
    - `VnStageUiTest` (5/5)
    - `VnScreenPlaybackTest` (1/1)
    - `ReaderSavedImageStateTest` (1/1)
    - `ReaderSelectionMediaPauseStateTest` (1/1)
    - `ReaderViewModelPersistenceTest` (20/20)
    - `HardcodedTextRatchetTest` (2/2)
  - Performance APK 云端打包与发布：`run #51629050474`（`2026-12-24T16:54:05Z` → `17:06:20Z`，**全绿 `success`**；构建自 `e8c1a62023a52a2ed53ab147e27e717e1e75173c`，`filtered-tests` + `*HardcodedTextRatchetTest` + `build_apk = true`）。
  - **最新预览包（`v1.39-preview`）**：`MoRead-v1.39-preview-performance.apk`（**28.64 MB / 30,026,743 字节**，更新于 `2026-12-24T17:06:16Z`）；下载直链 `https://github.com/wxz1844113521-lab/MoRead/releases/download/v1.39-preview/MoRead-v1.39-preview-performance.apk`。
- **已完成（一、角色名片紧凑化改版）**：
  1. `UnifiedCharacterCardList.kt`：去掉厚白大圆角卡片壳，改为极细墨线分隔行 + 44dp 圆角方图 + 姓名/主角/锁/轻别名紧凑同行 + 单行摘要 + 34dp 克制试听圆钮，393×852 一屏自然展示 **6 位角色**。
  2. `UnifiedCharacterDetailSheet.kt` & `UnifiedCharacterDetailComponents.kt`：去掉四大区块厚卡片壳改为轻薄纸墨分组 + 极细分隔线；**将底部「保存名片」移至顶栏右上角文字按钮「保存」**；3 张参考图槽位收小配单行提示；**姓名与性别（纸墨滚轮入口）同行排布**；压缩容貌/常服文本框初始高度，四大区块一屏尽收眼底。
- **已完成（二、MoonDock 灵动听书 7 项缺陷修复）**：
  1. `TheaterAmbientController.kt` + `ListenEngine.kt`：暂停/来电/失焦时传递 `paused = true`，`resolveAmbientTargetGain` 返回 `0f` 柔和淡出静音，恢复后平滑淡入（不再反向放大至 100%）。
  2. `AudiobookScriptViewModel.kt`：`revoiceSegment()` 仅在云端新音频真正合成成功后才替换 `audioPath`，取消/失败严保旧音频（仅显式选「跳过不朗读」才清空）。
  3. `VoicePoolTaxonomy.kt` + `VoicePoolAutoCaster.kt` + `AudiobookRoleExtractor.kt` + `AudiobookRepository.kt` + `TtsSettingsStore.kt`：增加 `ActiveAiProvider` 与 `filterVoicesForProvider`，按当前 `aiProvider.name` 过滤音色库（兼容 `providerHint.isBlank()` 历史条目）。
  4. `TheaterAmbientController.kt`：分离 `playingCustomPath` 与设置路径，`LOCAL_CUSTOM` 下重新导入本地新音频立即平滑切歌。
  5. `ReaderSelectionMediaViewModel.kt`：`speakResolvedWithPath()` 主动读取 `theaterSettingsStore.current().narrationStyle` 并同步 `ActiveNarrationStyle.current`。
  6. `SegmentTuneSheet.kt` + `ReaderSelectionMediaViewModel.kt` + `ReaderTransientOverlays.kt`：增加 `allowSkipRole: Boolean = true`（阅读页/舞台传 `false` 隐藏无效「跳过」）；`TapSpeakState` 记住最近一次 `instruction` 并回填，且经 `TapSentenceScriptSync.kt` 同步写回匹配剧本句段。
  7. `TtsVoiceLibraryScreen.kt` + `VoicePoolTaxonomy.kt`：新增 `formatVoiceDisplayTags`，将 `pool:male_youth` 等 11 类代号本地化为中文标签并隐藏未知 `pool:` 原始前缀。
- **已完成（三、SceneWeave 第三批收尾）**：
  1. **多版本配音候选（零 Room 变更）**：新增 `core/speech/SegmentVoiceTakeStore.kt`（`files/theater-takes/takes-v1.json`，最多保留 5 版成功音频，支持 `seedAndRecord` 保护既有旧音频）与 `feature/listen/SegmentTuneTakeBar.kt`；`SegmentTuneSheet` 在 ≥2 版时展示 `第 X / N 版` 左右切换、试听与采用，失败/取消绝不污染候选。
  2. **全屏舞台零重复复用正文插图 + 极简无壳对话区**：新增 `core/novel/NovelVnIllustrationReuser.kt`，接入 `NovelStageRepository.observeVnChapterData` 与 `NovelVnViewModel`（零重复生图扣费，不覆盖专属 VN 背景）；精修 `VnDialogueBox.kt` 为无壳深墨渐隐幕 + 克制名牌（情绪/版本标注）+ 引号对白提亮 + 严格单行防折行操作行（5 柱声波朗读、调教、自动、隐框 + 上/下一拍），保留既有无障碍 `contentDescription`，舞台内点击「调教」直接唤起多版本 `SegmentTuneSheet`。
  3. **回看抽屉融合「按图分幕 / 剧情回看」**：新增 `VnBacklogActs.kt` 与 `StageBacklogContent.kt`，在 `VnBacklogSheet` 与 `StageBacklogSheet` 顶部融合二段切换，零新增顶栏图标；点击任一分幕胶片卡直跳对应节拍。
- **门禁与预览核对**：
  - `py -3 scripts/check_governance.py` PASS（2062 源码文件，0 违规；所有改动存量文件均低于基线，零 Room 表变更）。
  - `strings_sceneweave.xml` 中英双语 **194/194** 严格 1:1 对齐；改动 `feature/` 文件硬编码中文扫描 **0 命中**。
  - 14 张新增/重拍亮/暗预览已下载至 `app/build/outputs/ui-preview/sceneweave-batch3-cloud/` 并逐张目视核对：零截断、零重叠。
- **已知备注 / 下一步**：
  - 本机 git 推送曾偶发 curl reset，`56ba1b5`、`69c8a3d`、`e8c1a62` 与本次快照经 GitHub REST API 直接提交至 `fork/main`；下次本机操作前建议先执行 `git fetch fork main && git reset --hard fork/main`。
  - 最新预览包已发布至 `v1.39-preview`，可直接下载覆盖安装并在真机复测：紧凑角色名片、灵动听书 7 项修复、多版本配音候选切换、全屏舞台复用正文插图与按图分幕回看。

---

## 历史记录

### 快照（2026-12-24 · SceneWeave 第二批：一图多格分镜 + 双闸门大视野中文草稿页 & 第一批 2 处视觉细修云端全绿，未发 APK）

- **主分支与远端**：`main` 为唯一主线并跟踪 `fork/main`（`wxz1844113521-lab/MoRead`）；原上游 `ovo066/MoRead` 为 `upstream` 且推送锁定 `DISABLED`，严禁推送。
- **最新关键提交（`fork/main`）**：第一批基线 `b2e233d` → SceneWeave 第二批 + 第一批 2 处视觉细修 `6622c3c` → `SelectionDirectIllustrationEngine` 快照字段与具名参数编译修复 `d1c2da7` → 三格对话样本阈值补齐 `5e105ef`（`[skip ci]`）→ 本次交接账本同步（`[skip ci]`）。
- **云端验证（`build_apk = false`，未发布或覆盖 `v1.39-preview` APK）**：
  - 全量 UI 预览与硬编码棘轮：`run #51614816227`（`2026-12-24T15:28:01Z` → `15:34:47Z`，**全绿 `success`**；**9 套件，76/76 全过：0 失败 / 0 错误 / 0 跳过**）：含 `SceneWeaveUiPreviewTest`(8/8)、`SceneWeaveBatch2UiPreviewTest`(8/8)、`HardcodedTextRatchetTest`(2/2) 及全部既有 `*Ui*PreviewTest` 全过。
  - 核心单测回归：`run #51617545714`（`2026-12-24T15:44:13Z` → `15:52:47Z`，**全绿 `success`**；**9 套件，42/42 全过：0 失败 / 0 错误 / 0 跳过**）：
    - `ComicPanelModeAndPromptTest` (6/6)
    - `SelectionDirectGateAndDraftTest` (4/4)
    - `ReaderArtInlineEditTest` (8/8)
    - `SelectionDirectAndSimpleModeTest` (2/2)
    - `ChapterNsfwAndHighFidelityPipelineTest` (3/3)
    - `CharacterCardSplitAndMigrationTest` (6/6)
    - `ReaderIllustrationCompareLogicTest` (5/5)
    - `ReaderIllustrationViewerTest` (6/6)
    - `HardcodedTextRatchetTest` (2/2)
- **已完成（第一批 2 处视觉细修）**：
  1. **统一角色名片列表页（`UnifiedCharacterCardList.kt`）**：多别名拆至独立轻副行，标题行仅保留「姓名 + 主角徽标 + 锁图标」，避免拥挤；宣纸亮色主题下适度加深别名、副文字、空态提示与锁定/试听图标对比度。
  2. **全屏拉帘对比视图（`ReaderIllustrationCompareOverlay.kt`）**：测量底部三键决策条高度，竖向分割中线在决策条上方干净收口不穿透；提亮暗色模式下右侧「删掉新版」图标与文字至暖珊瑚 `#FFB4AB`。
- **已完成（SceneWeave 第二批：2 大模块）**：
  1. **NovelAI V5 原生「一图多格」漫画分镜模式**：
     - 新增纯 Kotlin 模块 `ai/media/ComicPanelMode.kt` 与 `SelectionDirectComicSupport.kt`：默认严格 `SINGLE`（单张插画）与 `AutoComicStrategy.OFF`（关闭），不影响日常边读边画速度与表现。
     - 新增 `ComicPanelWheelPicker.kt`（单行纸墨入口「画面形式」→ 唤起 `MoReadWheelPickerSheet` 竖向滚轮切换单张/二格/三格/四格，无胶囊墙）与 `ReaderComicStrategyRow.kt`（自动配图策略单行滚轮：`关闭` / `精彩冲突/对话` / `积极使用`），零 Room 表结构变更（持久化至 `IllustrationExecutionSettingsStore` DataStore 与 `ImageRecipe.comicPanelCount` 默认 1）。
     - 接入选段直出卡、草稿确认页右上角芯片、单镜原地微调/重绘抽屉（`ReaderArtInlineEditSheet` / `ReaderInlineArtController` / `ReaderInlineArtPrompts`）及自动配图规划（`NovelAiIllustrationAutomationProcessor`）；完整复用第一批容貌/常服拆分与 NSFW 路由（亲密场景照常跳过常服、绝不回落审查模型）；`EmbeddedArtLayout` / `ReaderArtPlaceholderFeed` 适配多格漫画高度上限与最小长宽比。
  2. **选段直出「直接出图 / 先看草稿」双闸门 + 大视野中文草稿确认页**：
     - 新增 `ReaderSelectionDirectGateBar.kt`、`SelectionDirectDraftConfirmSheet.kt`、`SelectionDirectDraftConfirmParts.kt`；在选段直出卡提供克制双态切换 `直接出图`（默认）/ `先看草稿`，主阅读页零新增常驻按钮，写词/出图中均支持一键干净取消（取消 coroutine `Job` 并复位忙碌态）。
     - 大视野中文草稿确认页将 >60% 主视野留给大字号（`16~17.sp`）、宽行距（`25~28.sp`）中文画面描述编辑区；原文选段与英文提示词默认折叠为极简单行栏；右上角芯片可实时滚轮切换单张/二格/三格/四格；多格模式默认采用「顶部分格标签 + 单格大视野编辑区」，支持右上角「总览」切换纵向通读全部格；底部含快捷微调词、`重写草稿`、`确认出图`。
- **门禁与预览核对**：
  - `py -3 scripts/check_governance.py` PASS（2053 源码文件，0 违规；所有新增/修改文件均 < 500 行，零 Room 表变更）。
  - `strings_sceneweave.xml` 中英双语 **171/171** 严格 1:1 对齐；新增 `feature/` 与 `ui/` 文件零硬编码中文。
  - 全部 12 张相关亮/暗真渲染预览已下载至 `app/build/outputs/ui-preview/sceneweave-batch2-cloud/` 并逐张目视核对：零截断、零重叠，对比度清晰。
- **下一步**：待主人确认是否继续推进后续批次，或在需要真机体验时手动触发 `build_apk = true` 发布新预览包。

---

## 历史记录

### 快照（2026-12-24 · SceneWeave 第一批：统一角色名片 + 全屏拉帘对比 & 灵动听书联合云端全绿，未发 APK）

- **主分支与远端**：`main` 为唯一主线并跟踪 `fork/main`（`wxz1844113521-lab/MoRead`）；原上游 `ovo066/MoRead` 为 `upstream` 且推送锁定 `DISABLED`，严禁推送。
- **最新关键提交（`fork/main`）**：灵动听书基线入账 `a6c9832`（`[skip ci]`）→ SceneWeave 第一批（统一角色名片 + 容貌常服拆分 + 全屏拉帘对比）`0a669eb` → 听书 `MoReadRow` 编译修复 `a21fe23` → 拉帘对比亮色主按钮对比度与中线分段精修 `8826f7f`（`[skip ci]`）→ 本次交接账本同步（`[skip ci]`）。
- **云端联合验证（未覆盖 `v1.39-preview` APK）**：
  - 全量 UI 预览与硬编码棘轮：`run #51609270473`（`2026-12-24T14:55:24Z` → `15:03:15Z`，**全绿 `success`**，验证 `a21fe23` 联合编译、全部 `*Ui*PreviewTest` 与 `HardcodedTextRatchetTest`）。
  - 本批定向单测与精修预览：`run #51610816157`（`2026-12-24T15:04:35Z` → `15:12:49Z`，**全绿 `success`**；**7 套件，40/40 项单测全过：0 失败 / 0 错误 / 0 跳过**）：
    - `CharacterCardSplitAndMigrationTest` (6/6)
    - `ReaderIllustrationCompareLogicTest` (5/5)
    - `ReaderIllustrationViewerTest` (6/6)
    - `CharacterSectionArchitectureTest` (5/5)
    - `V1399NsfwCharacterAndPipelineTest` (8/8)
    - `SceneWeaveUiPreviewTest` (8/8)
    - `HardcodedTextRatchetTest` (2/2)
  - **`build_apk = false`，未发布或覆盖 `v1.39-preview` APK**（现有线上预览包仍为 `v1.39.12` 的 `MoRead-v1.39-preview-performance.apk`）。
- **已完成（灵动云端听书基线 `a6c9832` + 修复 `a21fe23`）**：
  - 保护原工作区未提交成果完整入账，含自然/剧场双档演播导演、11 类音色池自动配角、单句原地调教抽屉、本地轻量氛围音轨；修复 `SegmentTuneSheet.kt`、`TheaterAmbientSheet.kt`、`TtsVoicePoolUi.kt` 的 `MoReadRow` `trailing` 槽位与按钮居中作用域编译错误。
- **已完成（SceneWeave 第一批：2 大模块）**：
  1. **统一角色名片（零 Room 表结构变更）**：
     - 新增 `CharacterAppearanceSplitter.kt` 与 `CharacterCardStore.kt`（私有 JSON `files/nai-vision/character-cards-v1.json`），支持 `permanentAppearance`（恒定容貌）、`defaultOutfit`（默认常服）、`outfitCleared`（显式清空标记）、最多 3 张参考图与性别；无损兼容老书既有 `appearance`、参考图、造型时间线与绑定音色。
     - `HostCharacterProfileGateway` 自动提取时拆分写入容貌与常服（保留用户 `outfitCleared`）；`CharacterSnapshot` 新增可选默认字段 `permanentAppearance` / `outfitSplitActive`；`HostSoftCharacterSupport`、`ChapterNsfwRoutingSupport` 与 `SelectionDirectIllustrationEngine` 在拆分模式或 NSFW 下直接跳过「默认常服」整栏、严格保留「恒定容貌 + 主参考图」，显式清空常服时普通生图同样不注入常服词条（未拆分老数据仍保留词边界清洗兜底）。
     - 新增 `feature/characters/` 统一纸墨组件与 `UnifiedCharacterHubViewModel`（`UnifiedCharacterCardList`、`UnifiedCharacterDetailSheet`、`UnifiedCharacterDetailComponents`、`UnifiedCharacterVoicePicker`、`UnifiedCharacterModels`）；打通书籍详情「人物与音色」（`AudiobookRoleScreen`）、智绘中心角色分区（`IllustrationCenterCharacterSection`）及点句朗读浮条说话人跳转（`ReaderTransientOverlays` / `ReaderScreen`），保留 `MinimalCharacterCard.kt` 兼容既有测试；主阅读页零新增常驻按钮。
  2. **全屏查看器「拉帘对比」**：
     - 新增 `ReaderIllustrationCompareLogic.kt`、`ReaderIllustrationCompareOverlay.kt`、`ReaderIllustrationCompareChrome.kt`、`ReaderIllustrationViewerChrome.kt`，接入 `ReaderIllustrationViewer.kt` 与 `ReaderScreenIllustrationHost.kt`（同时将 `ReaderIllustrationViewer.kt` 瘦身至 425 行）。
     - 仅当当前镜头有 **≥2 张版本**时，呼出顶栏右上角才显示「对比（N）」按钮；原地重绘完成回到查看器时浮出 4 秒自动淡出的「新绘已完成 · 点此拉帘对比」窄胶囊。
     - 严格避让状态栏与导航栏；支持 1px 分段中线 + 居中双箭头圆钮拖拽揭帘（拖动时自动淡隐角标）、双指最高 3x 同步缩放与平移、短按单侧临时全览、底部三键决策条（2 版「左右互换」/ 3+ 版「选版本」、纸墨温润强调「采用新版」/ 柔和态「保留当前」、确认后「删掉新版」且仅剩 1 张自动退出对比）。
- **门禁与预览核对**：
  - `py -3 scripts/check_governance.py` PASS（2043 源码文件，0 违规；本批新增文件全部 <= 450~495 行，未触碰 Room 版本或表结构）。
  - `strings_sceneweave.xml` 中英双语 **115/115** 严格 1:1 对齐；`hardcoded-han-baseline.txt` 已收紧（`AudiobookRoleScreen.kt` 清零，`BookDetailAssets.kt` 26 → 25）。
  - 亮/暗双主题 8 张 SceneWeave 真渲染预览已下载至 `app/build/outputs/ui-preview/sceneweave-cloud/sceneweave/`（`index.html`）并逐张目视核对：零截断、零重叠，亮/暗对比度清晰（`03_curtain_compare_light/dark` 均已修复确认）。
- **已知边界 / 下一步**：
  - 预览图中的本地 `AsyncImage` 因 Robolectric 异步解码未在 200ms 截图帧内落盘显示（真机正常加载）；
  - 待下一步确认是否继续推进 SceneWeave 后续批次或手动触发一次 `build_apk = true` 发布真机测试包。

---

## 历史记录

### 快照（2026-12-23 · v1.39.12：ST 多图导演解除自然语言模型限制 + 6 项审查隐患集中修复云端全绿发包）

- **主分支与远端**：`main` 为唯一主线并跟踪 `fork/main`（`wxz1844113521-lab/MoRead`）；原上游 `ovo066/MoRead` 改名为 `upstream` 且推送锁定 `DISABLED`，严禁推送。
- **最新关键提交（`fork/main`）**：ST 自然语言解除限制 `4f5c537` → 6 项集中修复与回归单测 `545292c` → 可空类型与 `AtomicBoolean` 编译修复 `879a04f` → 停机文案外置双语与历史单测对齐 `df61cad` → `SelectionDirect` mock 补齐 `26c9794` / `f1e7b9a`（APK 对应，均带 `[skip ci]`）→ 本次交接账本同步（`[skip ci]`）。
- **云端验收与 APK**：GitHub Actions run `#51383504014`（attempt 2）全绿（`2026-12-23T16:38:53Z` → `16:58:26Z`；**37 套件，267 项单测：0 失败 / 0 错误 / 2 跳过**，含 `V13912AuditFixesTest`、`V13912StPresetNaturalLanguageTest`、`V13911PreGenAndUiPolishTest`、`NovelAiIllustrationAutomationProcessorTest`(8/8)、`SelectionDirectAndSimpleModeTest`(2/2)、`StChatu8CompatTest`、`HardcodedTextRatchetTest` 等全过）；已覆盖发布 `v1.39-preview` → `MoRead-v1.39-preview-performance.apk`（**28.36 MB / 29,740,639 字节**，更新于 `2026-12-23T16:58:22Z`）；下载直链 `https://github.com/wxz1844113521-lab/MoRead/releases/download/v1.39-preview/MoRead-v1.39-preview-performance.apk`。
- **ST 多图导演自然语言模型支持（`4f5c537`）**：解除 ST 多图预设对自然语言生图模型的拦截，优化自然语言组装、标点规范化、画幅透传与校验（不注入 NovelAI 默认负面词，不影响 NovelAI Tag 主路径）。
- **6 项审查隐患集中修复**：
  1. **批量预画停机隔离与通知去重**：`IllustrationAutomationDao` / `IllustrationAutomationRepository` 新增 `cancelQueuedPregenerate`（仅取消 `origin = 'PREGENERATE'` 排队任务，不改本书策略、不取消在读 `CURRENT` 章）；`BookPreGenSessionRegistry.markStoppedIfFirst` 保证通知原子去重；`ProgressReporter.beforeImageRequest` 与 `runAutomationPipeline` 仅对预画任务触发每日上限与熔断保护并确保停机通知必达；停机原因外置至 `strings_v13911.xml` 中英双语资源。
  2. **批量预画节奏隔离**：`effectivePreGen*`、`StreamingChapterIllustrationPipeline`、`NovelAiIllustrationAutomationProcessor` 与 `IllustrationAutomationWorker` 对 `CURRENT` 在读章绕过 `STEADY`/`BALANCED` 慢速并发与冷却节流，仅对 `PREGENERATE` 预画章生效。
  3. **划词直出 NSFW 清洗对齐**：`SelectionDirectIllustrationEngine.draftPrompt` 复用 `ChapterNsfwRoutingSupport.applyNsfwSnapshot`，安全剔除清洗后外貌变空的角色、同步清洗 `recipe.cast` 与孤立 `CHARACTER` 参考图，并在 `generateAndEmbed` 透传真实生成失败原因。
  4. **ST 多图导演读取本书配图密度**：`resolveChapterShotLimit` 在「每章镜头上限 = 自动」时按 `fallbackPolicy.density` 解析（保留 `ADAPTIVE` 既有章节长度缩放）；`streamStDirectorChapter` / `startStDirectorChapter` / `NovelAiIllustrationRuntime.startStDirectorChapter` 透传并按需从 DAO 读取本书实际策略。
  5. **OpenAI `chat/completions` 中转出图补漏**：`OpenAiMediaClient.generateImages(prompt, count, size)` 命中 `chat/completion` 时支持 `count > 1` 循环合并；`generateImagesViaChat` 忽略空白 `size` 不再拼出残缺 `"Canvas: ."`。
  6. **书籍详情页「批量预画」实时刷新与断点续画**：`BookIllustrationPreGenViewModel` 监听任务与插图变化实时刷新「今日已画」；`startPreGen` 传 `allPregenerate = true` 全标 `PREGENERATE`；`resumeAfterStop()` 通过 `resolvePreGenResumeRange` 自动定位上次范围内首个未完成章继续往后排。
- **门禁与数据库红线**：`python scripts/check_governance.py` PASS（2014 源码文件，0 违规）；未改 Room 版本号或表结构；`strings_v13911.xml` 中英 1:1 对齐；`HardcodedTextRatchetTest` 绿灯。
- **待办与下一步**：真机覆盖安装最新 `v1.39-preview` APK 复测：① 边挂稳健批量预画边看书，确认当前在读章不被降速且日限/熔断不误伤在读章；② 划词直出 NSFW 清洗；③ ST 多图预设搭配 GPT/自然语言模型与「每章镜头上限 = 自动」；④ 书籍详情页预画卡「今日已画」实时跳动与断点续画。

---

## 历史记录

### 快照（2026-12-23 · v1.39.11：书籍详情「批量预画插图」高颜值工作台 + 4 项真机体验与 UI 精修云端全绿发包）

- **主分支与远端**：`main` 为唯一主线并跟踪 `fork/main`（`wxz1844113521-lab/MoRead`）；原上游 `ovo066/MoRead` 改名为 `upstream` 且推送锁定 `DISABLED`，严禁推送。
- **最新关键提交（`fork/main`）**：功能与单测 `c74c8b8` → Kotlin IR suspend 默认参数修复 `169e5b2` → `AiClientException` 测试参数修复 `ba96525` → 预画入口卡排版精修 `7223cb8`（APK 对应，均带 `[skip ci]`）→ 本次交接账本同步（`[skip ci]`）。
- **云端验收与 APK**：GitHub Actions run `#51351409256` 全绿（`2026-12-23T14:05:38Z` → `14:18:49Z`；**22 套件，137/137 单测全过**，0 失败/错误/跳过：含 `V13911PreGenAndUiPolishTest`(8)、`V13911UiPreviewTest`(10)、`V13910*`(14)、`V1399*`(10)、`V1398UiAndPickerTest`(8)、`V1394UiRedesignPreviewTest`(10)、`ReaderIllustrationViewer*`(12)、`QuickPanelActiveTasksChapterTitleTest`(5)、`IllustrationAutomation*`(55)、`HardcodedTextRatchetTest`(2)）；已覆盖发布 `v1.39-preview` → `MoRead-v1.39-preview-performance.apk`（**28.35 MB / 29,723,247 字节**，更新于 `2026-12-23T14:18:45Z`）；下载直链 `https://github.com/wxz1844113521-lab/MoRead/releases/download/v1.39-preview/MoRead-v1.39-preview-performance.apk`。
- **模块一（书籍详情批量预画插图工作台，零 Room 表变更、零低电量保护）**：
  - 新增 `IllustrationPreGenSettingsStore`（Preferences DataStore，带 `inMemory()` 测试工厂，持久化章数/节奏/日限/熔断）与 `BookPreGenSessionRegistry`（`StateFlow` 进程内会话上下文与停机摘要）；`IllustrationAutomationRepository` 复用 `generatedToday` 查询。
  - 新增 `PreGenGuardrails.kt` 并接入 `IllustrationAutomationWorker` / `IllustrationAutomationPipelineScheduler` / `NovelAiIllustrationAutomationProcessor` / `StreamingChapterIllustrationPipeline` / `StreamingShotBatchExecutor`：落地三档出图节奏（`STEADY` 1/1/3.5s、`BALANCED` 1/2/1.5s、`FAST` 2/用户并发/默认）、每日预画上限优雅停机（不标 `FAILED`）与连续 3 章失败自动熔断（成功归零）+ 非进行中通知。
  - 新增独立轻量 `BookIllustrationPreGenViewModel`（不改 `BookDetailViewModel` 签名）、`BookIllustrationPreGenCard`（挂 `detail-assets` 下方，继承书封氛围色，含空闲/运行/日限/熔断态，二层舒展排版零截断）与 `BookIllustrationPreGenSheet` + `BookIllustrationPreGenPickers`。
- **模块二（4 项真机体验与 UI 精修）**：
  - `ReaderArtQuickSheet` 高低频重排：全屏四格 `提示词/定位原文/智绘精修/保存`，正文四格 `全屏查看/提示词/智绘精修/保存`；`分享/设为封面`（及正文模式 `定位原文`）收进「更多操作」。
  - `QuickPanelActiveTasksStrip` 清晰分层「进行中任务」与「未完成/失败」（含无活跃 `live` 的旧 `PLANNED` 残章），行尾提供一键「补画」与「清除」；`IllustrationSessionGeneration` 增加瞬时错误（429/500/502/503/504/网络/超时）1 次安全短重试。
  - `ReaderIllustrationQuickPanel` 批量区去重为两个一键直达按钮「往后连画 3 章 / 5 章」。
  - 智绘中心 `IllustrationCenterCreateSection` 移除旧版 `ChapterPlanDialog` 弹窗外壳，新增 `NovelAiGlobalPlanSupport.pickChapterWithGlobalLimit()` 读取全局镜头上限直跑（保留旧文件兼容既有单测）。
- **门禁与 UI 真渲染预览**：`python scripts/check_governance.py` PASS（2012 源码文件，0 违规）；`strings_v13911.xml` 中英 87/87 严格 1:1 对齐；`feature/` 与 `ui/` 零新增硬编码中文；未改 Room 版本/表结构；亮/暗 10 张 v1.39.11 预览已下载至 `app/build/outputs/ui-preview/v13911-cloud/v13911/`（`index.html`）并逐张目视确认零截断、零重叠。
- **待办与下一步**：真机覆盖安装最新 `v1.39-preview` APK 复测：① 书籍详情页批量预画工作台（范围/节奏/日限/熔断）；② 插图操作抽屉高低频四格；③ 快捷面板旧残章「补画」与去重连画 3/5 章；④ 智绘中心一键直跑规划。

---

## 历史记录

### 快照（2026-12-23 · 仓库整理：main 扶正、旧分支/标签清理、文档归档、工作区清零）

- **主分支与远端**：`main` 为唯一主线并跟踪 `fork/main`（`wxz1844113521-lab/MoRead`）；原上游 `ovo066/MoRead` 已改名为 `upstream`，推送地址锁定为 `DISABLED`，仅只读参考、严禁推送。
- **最新关键提交**：基于 v1.39.10 交接 `27313e2`（完整保留全部迭代历史）建立 `main`；随后为本次仓库整理提交（`[skip ci]`，见 `git log -1`）。
- **工作流调整**：`.github/workflows/android-ci.yml` 移除 `push` / `pull_request` 自动触发，仅保留 `workflow_dispatch:`；`.github/workflows/cloud-dev-verify.yml` 在 `on.push.branches` 增加 `main`（保留 `feature/**`、`cloud/**`），差异基线改取 `origin/main`；`.github/workflows/release.yml` 发布说明路径改到 `docs/archive/releases/`。
- **门面更新**：`README.md` / `README.zh-CN.md` 顶部改为个人定制版说明与 `wxz1844113521-lab/MoRead` 的 `v1.39-preview` Release 下载入口，并保留基于原作者 `ovo066/MoRead`（GPL-3.0）二开的致谢、原仓链接与许可说明。
- **线上清理**：删除 `fork` 旧分支 `feature/novelai-worldbook-rebuild`、`develop`、`feature/v139-illustration-flow-redesign`、`archive/task-a-20261210`，本地仅保留 `main`；删除 `fork` 与本地 6 个无效旧测试标签 `debug-latest`、`performance-20261215`、`performance-20261215-center`、`performance-20261215-center2`、`performance-20261215-chapter-flow`、`performance-latest`；`v1.39-preview`、`v1.6.0`、`baseline/moread-1.28.0` 原样保留。
- **仓库整理**：`docs/` 历史阶段文档归档至 `docs/archive/`（`handoffs/`、`plans/`、`releases/`、`reviews/`、`GOVERNANCE_REPORT-2026-12-07.md`、旧规划与评估文档）；顶层保留 `AGENT_HANDOFF.md`、`images/`、`BUILD_NOTES.md`、`CODE_MAP.md`、`LOCALIZATION.md`、`READER_STYLE_CSS.md`、`TABLET_UI.md`、`WORKTREE_GUIDE.md`；`FilmMaster_DNA_精简视觉设定集.json` 无代码/脚本引用，移入 `docs/archive/`；清理未跟踪草稿 `V134UiGalleryPreviewTest.kt`、`V135UiGalleryPreviewTest.kt` 与 `scripts/__pycache__/`，`.gitignore` 增加 `__pycache__/` 与 `*.pyc`；还原 `hardcoded-han-baseline.txt` 换行符差异。
- **门禁与工作区**：`python3 scripts/check_governance.py` PASS（0 违规）；`git status` 完全干净；未改动 `app/src/main/` 任何正式业务代码。
- **保留未删项**：`v1.39-preview` 标签与 Release 未删除或覆盖；上级目录 `_phone_backup`、`KeyNest`、`_research`、`_stda`、`ST导演蒸馏交付_20261217` 及 `.md` 文档未触碰。
- **待办与下一步**：真机覆盖安装最新 `v1.39-preview` APK 复测 v1.39.10 的四项（3~4 路并发当前章优先、队首章失败后恢复后续排队章、单章取消竞态、通知栏当前章优先）；GitHub 网页端可按需确认仓库可见性等设置。

---

### 快照（2026-12-23 12:51 +08:00 · v1.39.10：双章并发调度与优先级全量修复 + 3 处收口优化云端全绿发包）

- **活跃分支与远端（当时）**：`feature/v139-illustration-flow-redesign`（仅推 `fork` = `wxz1844113521-lab/MoRead`，严禁推 `origin` / 擅自合 `develop`）；基线 `develop` 已同步 `fork/develop`（`fda9785`），旧快照 `feature/task-a` 已归档至 `fork/archive/task-a-20261210`（`8fcc374`）。后续整理见顶部快照。
- **最新关键提交（远端 `fork`）**：v1.39.10 主提交（含 8 项 review 修复与 3 处收口优化）`c787156` → `autoAdopt` 变量作用域修复 `3c49be3`（APK 对应）→ 交接账本同步 `27313e2`（`[skip ci]`）；前序 v1.39.9 为 `2e19519` / `3ecc1d4`。
- **云端验收与 APK**：GitHub Actions run `#51248562498` 全绿（`2026-12-23T04:37:05Z` → `04:50:41Z`；**20 套件，106/106 单测全过**，0 失败/错误/跳过：含 `V13910ConcurrencySchedulingTest`(7)、`V13910ReviewFixesTest`(6)、`V13910StreamingRecoverRaceTest`(1)、`IllustrationAutomationAvailabilityTest`(17)、`IllustrationAutomationCancelAndGuardTest`(5)、`V1399*`、`BackgroundLlmGateTest`、`IllustrationPlanningThrottleTest`、`IllustrationLiveProgressStoreTest`、`V1395FlowPipelineTest`、`V1396PlaceholderAndReplanTest`、`HardcodedTextRatchetTest`）；已覆盖发布 `v1.39-preview` → `MoRead-v1.39-preview-performance.apk`（**28.28 MB / 29,650,383 字节**，更新于 `2026-12-23T04:50:38Z`）；下载直链 `https://github.com/wxz1844113521-lab/MoRead/releases/download/v1.39-preview/MoRead-v1.39-preview-performance.apk`。
- **本轮完成（v1.39.10）**：
  - **并发调度与优先级全量落地 + 8 项 review 修复**：`BackgroundLlmGate` 统一独占/双并发信号量与交错启动；`ChapterImagePriorityGate` 按 `bookId` 动态重算当前章并支持快车道预留；`IllustrationAutomationPipelineScheduler` 接入任务流/并发流实时唤醒、单章精确取消与 `settledTaskStamps` 防忙轮询；新增 `AutomationForegroundArbiter` 锁定通知栏优先展示当前在读章；`IllustrationLiveProgressStore` 支持 `requestKey` 去重；`StreamingChapterIllustrationPipeline` 注册 `activeGeneratingSessions` 防并发 `recover()` 误标中断（并修复 `autoAdopt` 作用域编译错误）。
  - **3 处收口优化与单测**：① `ChapterImagePriorityGate` 将 `pregenAllowance` 收紧为 `if (maxLimit >= 2) 1 else 0`（3~4 路高并发下预画章最多占 1 路，剩余 1~3 路全留给当前在读章）；② `IllustrationAutomationScheduler.scheduleBook` 跳过队首 `FAILED`/`WAITING_FOR_READER` 阻断章，继续校验并拉起后续 `QUEUED` 章；③ `IllustrationAutomationPipelineScheduler` 改为 `CoroutineStart.LAZY` 先登记 `activeJobs` 与 `invokeOnCompletion` 再 `job.start()`（含启动前取消幂等清理），封死刚启动瞬间点取消的竞态。补齐 `maxPermits=4` 与 `scheduleBook` 跳过队首失败章回归单测。
- **当时门禁与遗留**：`check_governance.py` PASS（2004 源码文件，0 违规）；`feature/` 与 `ui/` 零新增硬编码中文；未改 Room 版本/表结构；当时保留未跟踪草稿 `V134UiGalleryPreviewTest.kt`、`V135UiGalleryPreviewTest.kt`、`docs/reviews/` 及 `scripts/__pycache__/`（已在本次整理中清理/归档）；`hardcoded-han-baseline.txt` 仅为 CRLF/LF 提示未提交。

### 快照（2026-12-23 09:46 +08:00 · v1.39.9：NSFW 空外貌修复 + 章间流水线重叠与规划并发(1/2) + 排队进度条误显修复）

- 提交 `858cb4b` → `8ced7ab` → `2e19519`（交接 `3ecc1d4`）；Actions run `#51219515901` 全绿（19 套件，105/105 单测全过），`MoRead-v1.39-preview-performance.apk`（28.28 MB / 29,650,383 字节，更新于 `2026-12-23T01:46:21Z`）。
- 要点：根治 NSFW 空外貌报错；`IllustrationExecutionSettingsStore` 新增 `planningConcurrency`（1/2）；拆出 `IllustrationAutomationPipelineScheduler` 实现章间流水线重叠与 `ChapterImagePriorityGate` 当前章优先；隐藏纯 `QUEUED` 无进度任务动态滚动条；对齐旧单测 MockK 夹具。

### 快照（2026-12-22 21:54 +08:00 · v1.39.8 最终版：原地操作+实时进度+加密多密钥池+跨方案轮换真跑通云端全绿发包）

- 提交 `f270291` / `4f1b0c9`，Actions run `#51069429036`（attempt 2）32 套件 237/237 全过，`MoRead-v1.39-preview-performance.apk`（28.26 MB / 29,629,499 字节，更新于 `2026-12-22T13:53:35Z`）。

### 快照（2026-12-22 17:51 +08:00 · v1.39.7 全屏查看器长按插图操作抽屉 + 真实章节名统一修复云端全绿发包）

### 快照（2026-12-22 14:36 +08:00 · v1.39.6 恢复正文实时规划占位 UI + 根治旧版本章节重规划失败云端全绿发包）

### 快照（2026-12-22 12:41 +08:00 · v1.39.5 流式并发闭环根治 + 画本章 P0 修复 + 5 项 Review 打磨云端全绿发包）

### 快照（2026-12-22 11:05 +08:00 · v1.39.4 真机 7 项修复与体验重构云端全绿发包）

### 快照（2026-12-22 10:27 +08:00 · v1.39.3 整章无缝 NSFW + 构图多样化 + 按需高还原精画云端全绿发包）

### 快照（2026-12-22 00:22 +08:00 · Priority B 全 App 界面大扫除云端全绿发包）

- **活跃分支与远端**：`feature/v139-illustration-flow-redesign`（仅推 `fork` = `wxz1844113521-lab/MoRead`，严禁推 `origin` / 擅自合 `develop`）；基线 `develop` 已同步 `fork/develop`（`fda9785`），旧快照 `feature/task-a` 已归档至 `fork/archive/task-a-20261210`（`8fcc374`）。
- **最新关键提交**：Priority B 主提交 `bcaf7b1` → 编译修复 `0a19118` → 基线锁与 locale 修复 `4c94abe`（APK 对应）→ 本次交接账本同步（`[skip ci]`）。
- **云端验收与 APK**：GitHub Actions run `#50841932440` 全绿（10 套件，43/43 单测全过）；已覆盖发布预发布 tag `v1.39-preview` → `MoRead-v1.39-preview-performance.apk`（28.11 MB / 29,473,087 字节，更新于 `2026-12-21T16:21:38Z`）；下载直链 `https://github.com/wxz1844113521-lab/MoRead/releases/download/v1.39-preview/MoRead-v1.39-preview-performance.apk`。
- **本轮完成（Priority B · 全 App 界面大扫除与减法）**：
  - 低权重伴读/批注收拢：伴读悬浮球默认关闭（`ReaderSettingsRepository` / `SettingsViewModel`）；阅读页「AI 伴读」移入右上角「更多」二级菜单且移除平板顶栏一级入口；划词工具栏默认首排改为 `生图 / 朗读 / 复制 / 词典 / 翻译`（`划线/提问` 收进「更多」）；书籍详情 `NotesSection` 默认折叠。
  - 纸墨数字滚轮统一：新增 `MoReadWheelPresets.kt`（共享单行入口 + 滚轮选项 helper）；睡眠定时 `SleepTimerSheet`、听书 `TtsTuningSections`（语速/音量/音调/字数/并发/重试/预合成）、自动阅读 `ReaderAutoReadControls`、视觉小说 `VnPlaybackSettings` 与 `NovelStageChoiceRow`、阅读快速面板预画章数、智绘向导预画/自定义张数、创作页候选张数全部迁入 `MoReadWheelPickerSheet`。
  - 高影响 UI 瑕疵与双语治理：生图服务商 7 颗圆胶囊墙改为单行入口 + `ProviderPickerDialog`；本书画风覆盖改开关（去双排胶囊堆叠）；生成确认弹窗预设改单行 + 列表弹窗；拆出 3 个子文件保持 `check_governance.py` 0 违规（1954 文件）；新增 `strings_priority_b.xml` 双语 105/105 对齐，清理 **88 处硬编码中文**并收紧 `hardcoded-han-baseline.txt`（`SleepTimerSheet`/`TtsTuningSections`/`ReaderAutoReadControls` 清零）。
  - 验收画廊：新增 `PriorityBUiSweepPreviewTest` 亮/暗 12 张截图 + `PriorityBWheelAndDefaultsTest` 单测，本地画廊 `app/build/outputs/ui-preview/priority-b-cloud/priority-b/index.html`（20 文件）。
- **本地遗留 / 已知边界**：未跟踪草稿 `V134UiGalleryPreviewTest.kt`、`V135UiGalleryPreviewTest.kt`、`docs/reviews/` 完整保留；3 个历史未对齐旧测试不在本轮改动内（`StChatu8CompatTest`、`Wave1HostAndAutomationTest`、`ReaderIllustrationQuickPanelTest`）。
- **待办与下一步**：① 真机安装最新 `v1.39-preview` APK 复测 Priority B（划词首排生图/朗读、伴读入口收拢、睡眠定时/TTS/自动阅读/VN/向导滚轮、服务商弹窗）；② 推进整章自动配图无缝 NSFW 模式、分镜构图多样化与按需高还原重画档；③ 视情况对齐上述 3 个历史测试。

---

### 快照（2026-12-21 22:56 +08:00 · v1.39.2 云端全绿发包 + 远端预设就位）

- **活跃分支与远端**：`feature/v139-illustration-flow-redesign`（仅推 `fork` = `wxz1844113521-lab/MoRead`，严禁推 `origin` / 擅自合 `develop`）；基线 `develop` 已同步 `fork/develop`（`fda9785`），旧快照 `feature/task-a` 已归档至 `fork/archive/task-a-20261210`（`8fcc374`）。
- **最新关键提交**：代码/APK `a5c60e5`（功能主提交 `b8c96f8`）→ 云端预设 `.agents/` `e2f7dab`（`[skip ci]`）→ 本次交接账本同步（`[skip ci]`）。
- **云端验收与 APK**：GitHub Actions run `#50813946377` 全绿（32 套件，168/168 单测全过）；已覆盖发布预发布 tag `v1.39-preview` → `MoRead-v1.39-preview-performance.apk`（28.05 MB / 29,409,851 字节，更新于 `2026-12-21T13:59:12Z`；注意 Release 页面 `target_commitish` 元数据可能仍显示旧 SHA，但 `.apk` 附件本身为 `a5c60e5`）；下载直链 `https://github.com/wxz1844113521-lab/MoRead/releases/download/v1.39-preview/MoRead-v1.39-preview-performance.apk`。
- **最近完成（v1.39 → v1.39.2）**：
  - v1.39（`ce0dada`）：精简选段直出卡并全页面接线（R1–R13）、NSFW 防静默回落审查模型、`sfwOnlyPresetIds` 黑名单路由、词边界服饰清洗、CI 直链发包。
  - v1.39.1（`0fd9cbe`，`#50794162563`，190/190）：`18dp` 页眉细条防遮挡、砍掉旧默认策略弹窗、动态 `1..4` 并发与去 `1.2s` 强冷却、同书章序串行优先当前章、流式锚点游标递增、ST/内置统一镜头上限、收窄 `PAGE_GUARD_CHARS`。
  - v1.39.2（`a5c60e5`，`#50813946377`，168/168）：创作页单镜删除/清空会话 + 中文状态徽标 + 排除 `ADOPTED` 误算生成；修复 `cancelTask` 8 状态 SQL 与 Worker 防覆盖/强停；队列对齐真实章节名与状态；生图设置与抽屉改单行 + `MoReadWheelPickerSheet` 数字滚轮（并发 `1~4`，镜头 `自动/不限/1~20`）；书架底栏收薄至 `56dp` + 纸墨渐隐遮罩。
  - 云端工作流（`e2f7dab`）：新增 `.agents/environment.json` 与 `.agents/skills/moread-cloud-workflow/SKILL.md`；本地构建缓存清理完毕（仓库 ~119 MB，0 Java 进程）。
- **本地遗留（未入库，云端不可见）**：未跟踪草稿 `app/src/test/java/com/mozhi/reader/feature/illustrationv2/V134UiGalleryPreviewTest.kt`、`V135UiGalleryPreviewTest.kt`、`docs/reviews/`；gitignore 私有文件 `AGENTS.md`、`CLAUDE.md`、`DECISIONS.md`、`local.properties`；仓外 `D:\MoRead-perf-20261212`（~227.7 MB）。本地预览画廊：`app/build/outputs/ui-preview/v139-cloud/v139/`（`index.html` / `v1392.html`）。
- **待办与下一步**：① 真机安装复测 v1.39.2 新包（底栏渐隐、滚轮、取消任务、真实章名、删镜头、顶部细条）；② **Priority B**：全 App 界面大扫除与做减法（收起低权重伴读/批注入口，其余数字/挡位统一滚轮）；③ 整章自动配图无缝 NSFW 模式、分镜构图多样化与按需高还原重画档；④ 在 Antigravity 绑定远端项目 `wxz1844113521-lab/MoRead` 并配置 `GH_TOKEN`。

---

## 当前状态（2026-12-17 11:05 · 第五轮：真机推送测试并修复 5 个实测问题；已重编/安装/复验；未真机付费、未提交）

- 已把第四轮 APK 安装到 6e2aaa98 真机复测（adb），并将发现的问题当场修复、重建、覆盖安装、复验。详见 `docs/design/vision-20261217-phone-test-report.md` 第六节与 `PROGRESS.md` 顶部 11:05 条。
- 修复项：
  1. `ReaderScreen.openIllustrationViewer` 增 `chapterIndex == state.currentChapterIndex` 过滤（查看器由 6/6 变为本章 4/4）。
  2. `IllustrationCenterCharacterSection` 新增造型默认章改为 `latest + 2`（无造型用 `character.sinceChapter + 1`），不再默认撞已有造型章。
  3. `IllustrationCenterShotDetail` 审核失效但 `!canAnalyze` 时改文案为“审核已失效（已采用的插图仍可正常使用）”。
  4. `IllustrationCenterGallerySection` 筛选时头部数量显示 `filtered / total 张`。
  5. 长按快捷修改透传意图：`ReaderIllustrationRequest.editHint` → `SavedStateHandle` Bundle 字段 → `NovelAiIllustrationViewModel.accept` 写补充说明（`pendingEditHint` 防 `restoreSelection` 覆盖）→ `IllustrationCenterScreen` 设 `focusSelectionKey` 强制创作分区选段步骤（`IllustrationCenterCreateSection` 等 `session != null` 后 `stageOverride=0`）；`ReaderScreen.quickEditHint(label)` 提供 6 种说明。
- 复验：单击正文插图查看器 4/4；造型新增默认第 4 章且无红字警告；长按「换个表情」落「选段」且输入框显示「换个表情：保持原文场景、服装与画风，调整角色的表情与情绪表现。」；快速面板、分享、双击空白、长按菜单、图库收藏筛选均正常。
- 已知边界/未改：视觉记忆旧错误条目不会自动清理（新提取已过滤误判）；当前章源标题“第2章”与内部第 3 章错位（数据原因）；正文长按“局部重绘”仅把意图带入补充说明，真正蒙版重绘仍在图库详情（512×512 蒙版待真机/付费验证）；未 commit/push。
- 最新 APK：`app/build/outputs/apk/performance/app-performance.apk`，2026-12-17 11:03:06，28,462,547 字节，SHA-256 `6723B02731033479B90E1392E45337F43BC7046F92142D172F160478D17DF54F`，已安装在手机。

## 当前状态（2026-12-17 10:10 · 第四轮整改：去剧透限制 / 取消省电与网络限制 / 设置页重写 / 修 A1–A8 与不顺手项；编译/定向单测/APK 通过；未真机、未提交）

- 工作树 `MoRead-worktrees/novelai-worldbook`，分支 `feature/novelai-worldbook-rebuild`，HEAD `c5089f7`；**未 git commit/push**，既有未提交改动保留。用户本轮要求：① 删除剧透式设计风险限制（阅读前即可分析、设计、生成章节配图）；② 取消所有省电模式/Wi‑Fi/移动网络限制设置；③ 重做智绘中心设置页 UI；④ 修 A1–A8 明显错误；⑤ 包括不顺手的地方也要修改。用户明确本轮不做真机测试，起床后自测；未触发真实付费请求。
- 逐项对应与改动清单见 `PROGRESS.md` 顶部 2026-12-17 10:10 条及 `docs/design/vision-20261217-phone-test-report.md` 第四节。要点：
  - 去剧透：`NovelAiIllustrationRuntime.context()/snapshot()` scope 统一 `ReadingScope.upto(chapterIndex, Int.MAX_VALUE)`，删除已读范围报错，`networkAllowsAutoAnalysis()` 恒 true；`ReaderCharacterLibraryViewModel.scope()`、`CharacterAutoAnalysisCoordinator`、`IllustrationQueue`、`NovelAiIllustrationAutomationProcessor`、`ImageConsistencyRepository` 去掉已读/预生成等待限制。
  - 去限制：`IllustrationAutomationPolicy` 删 `wifiOnly/pauseOnLowBattery`，Repository/Entities/Dao/Mapper/向导/Worker/Scheduler（仅 `NetworkType.CONNECTED`）及角色分析设置同步移除；`IllustrationAutomationRepository` 新增 `cancelTask(taskId, now)`。
  - 设置页：`IllustrationCenterSettingsSection.kt` 重写为统一卡片流；`IllustrationCenterAdvancedPanel.kt` 重写为真实六层预览 `runtime.previewPromptLayers` + 权重编辑 + 持久化蒙版 `runtime.maskFile(bookId)`（512×512 PNG）；`AiMediaGenerationService.generateIllustration` 新增 `maskPath` 随图生图附 mask。
  - A1 查看器避让状态栏/导航栏、白色按钮、新增分享；A2 单击正文插图直达全屏查看器；A8 双击正文空白打开快速配图面板 + 新文件 `ReaderArtQuickSheet.kt` 长按轻量菜单；A3/A7 图库重写（筛选/相册卡/详情设封面·收藏·重绘·删除）+ 蒙版重绘入 `IllustrationCenterViewModel`；A5 视觉记忆人名过滤/短 traits/按当前阅读进度附近取 5 章；A6 `EmbeddedArtLayout.fitEmbeddedArtBlock` 收矮图片避免半页空白 + 图注优先 `displayName`/原文摘要。
  - 不顺手项：快速面板关闭按钮/紧凑头/FlowRow/重排 + 任务排序与取消；规则面板去重；导演预设去重复 chip、FlowRow；造型参考图改图库多选 + 同章覆盖警告 + 删除确认；提示词来源折叠 + 失效重新分析直达；导出范围校验与实时区间提示。
- 验证：`:app:compileDebugKotlin` / `:app:compileDebugUnitTestKotlin` 通过；定向单测第一批 10 类 64 项、第二批 6 类 13 项全部通过（`ReaderIllustrationQuickPanelTest` 曾因布局顺序失败，调整后单独重跑通过）；`:app:assemblePerformance` 成功（6m44s）。
- **最新 APK**：`app/build/outputs/apk/performance/app-performance.apk`，2026-12-17 10:10:07，28,462,547 字节，SHA-256 `E32AB68DCC7AEF323B812CF0C48C36A2DAC41FF4BD9D4C204C4D5CC2FF23AE22`（未安装到手机）。
- 仍为已知边界：蒙版固定 512×512 方形 PNG，与 NovelAI 原图/蒙版尺寸匹配未真机/付费验证；图库未单列版本维度筛选；未跑全量单测、未真机。
- 起床后建议加测：智绘中心设置页新卡片排布与重开向导 → 高级创作保存蒙版后图库详情「局部重绘」是否带蒙版发起 → 阅读页单击插图全屏查看（顶部/底部避让、分享按钮）→ 双击正文空白打开快速配图、长按插图轻量菜单各快捷修改 → 快速面板关闭按钮/任务取消 → 角色「造型」图库多选参考图与同章覆盖警告 → 提示词来源折叠与重新分析 → 导出范围输入越界/反序报错 → 视觉记忆按当前进度提取且无错误人名条目。

## 当前状态（2026-12-17 01:45 · 夜间第三批增量补齐 02/03/04/06/07 细节；编译/定向单测/APK 通过；未真机、未提交）

- 工作树 `MoRead-worktrees/novelai-worldbook`，分支 `feature/novelai-worldbook-rebuild`，HEAD `c5089f7`；**未 git commit/push**。详细记录见 `docs/design/vision-20261217-overnight-progress.md` 第六节；前两批见第四/五节与下方两条。
- 本批新增/修改：
  - 02：`LookEditDialog` 增加同框独立提示词标签（`LookSpec.tags`）与角色参考图资产 ID（`LookSpec.referenceIds`，≤3）；造型时间线条目支持删除（`ReaderCharacterLibraryViewModel.deleteLook`）。
  - 03：新增 `IllustrationCenterAdvancedPanel`（设置分区）——权重编辑、蒙版入口、基于 `PromptRuleEngine.compose` 的最终提示词预览；`PromptWeightStore` 权重在 `NovelAiIllustrationRuntime.snapshot` 拼入 `style.tags`。
  - 04：`PromptWeightStore.kt`（`nai-vision/prompt-weights-v1.json`，`(tag:weight)` 语法）；`MaskPainterDialog` 8×8 网格蒙版绘制并保存 64×64 PNG 到 `nai-vision/masks/`（配合既有 `ImageRequest.mask` / `action=infill` 载荷）。
  - 06：`ReaderIllustrationViewer` 底部接入 `ImageExportActions`（保存相册/导出/分享）。
  - 07：`VisionMemoryExtractor.extractInferredMemories` 生成 `AI_INFERRED` 氛围条目（夜色/黄昏/雨天/雪景/暖光）；`VisionMemoryViewModel.extractFromRecentChapters` 同时入库 `NOVEL_TEXT` 与 `AI_INFERRED`。
- 验证：`:app:compileDebugKotlin` / `:app:compileDebugUnitTestKotlin` 通过；定向单测 `CharacterDnaTest`(7)、`VisionMemoryTest`(7)、`VisionMemoryExtractorTest`(3)、`NovelAiInpaintPayloadTest`(3) 通过；`:app:assemblePerformance` 成功（3m47s）。
- **最新 APK**：`app/build/outputs/apk/performance/app-performance.apk`，2026-12-17 01:44:32，28,413,147 字节，SHA-256 `73327BEC7B45C49A1A3FAB88ABDBE195D335EEFCE94BDE61F0436B6B34A60B70`（取代第二批 `CA16072C…`，未安装到手机）。
- 仍为已知边界：08 便携包完整恢复导入/章节扉页与标题插画/重分章迁移/批量替换/JPEG-PNG 选择与体积预估；06 长按轻量修改菜单与双击正文空白配图未接手势（轻量操作通过编辑弹窗 + 智绘中心可达）；04 蒙版保存后自动送入 infill 的运行链路、Vibe 参考图选择入口；未跑全量单测、未真机。
- 起床后建议加测：智绘中心设置分区「高级创作」添加权重标签并生成看提示词是否出现 `(tag:1.20)` → 打开蒙版绘制弹窗保存看路径提示 → 角色造型弹窗填写同框提示词/参考图并删除某条造型 → 视觉记忆「从章节提取」后确认出现 AI 推断条目（世界类）→ 阅读页插图弹窗「全屏查看本章插图」底部保存/导出/分享。

## 当前状态（2026-12-17 01:35 · 夜间第二批增量补齐 06/03/02/07/08；编译/定向单测/APK 通过；未真机、未提交）

- 工作树 `MoRead-worktrees/novelai-worldbook`，分支 `feature/novelai-worldbook-rebuild`，HEAD `c5089f7`；**未 git commit/push**，既有未提交改动保留。详细记录：`docs/design/vision-20261217-overnight-progress.md` 第五节。
- 本批新增：
  - 06：阅读页插图展示方式（自然/沉浸/小型/折叠/全屏/纯文字，偏好 `reader_illustration_display`）、`ReaderArtTools`「设为封面」、`ReaderIllustrationViewer` 接入阅读页（插图弹窗「全屏查看本章插图」）。
  - 03：`PromptLayers.kt`（六层 + 变量 `{{name}}`/`{{name=默认}}`/`{{name:默认}}` + 冲突检测）、`PromptVariableStore.kt`、运行时 `augmentedLore` 变量解析、`IllustrationCenterRulePanel`（简易/专家双模式 + 冲突 + 变量编辑）。
  - 02：`CharacterDna.kt`（别名合并建议/冲突检测/造型时间线/按章取造型）；`ReaderCharacterLibraryViewModel.saveLook/addAlias`；角色卡片显示别名与造型时间线、「造型」弹窗、编辑别名、顶部「角色 DNA 一致性」冲突与一键合并。
  - 07：`VisionMemoryExtractor.kt` 离线正文提取（人物外貌句式/场景/物品/世界，来源 `NOVEL_TEXT`）；`VisionMemoryViewModel.extractFromRecentChapters()`；视觉记忆「从章节提取」按钮。
  - 08：导出弹窗新增章节范围输入（起始章/结束章），经 `BookDetailViewModel.exportIllustratedEpub(uri, chapterRange)` 传入导出器。
- 验证：`:app:compileDebugKotlin` / `:app:compileDebugUnitTestKotlin` 通过；定向单测 `CharacterDnaTest`(7)、`VisionMemoryTest`(7)、`VisionMemoryExtractorTest`(3)、`NovelAiInpaintPayloadTest`(3) 通过；`:app:assemblePerformance` 成功（3m58s）。
- **最新 APK**：`app/build/outputs/apk/performance/app-performance.apk`，2026-12-17 01:33:14，28,396,763 字节，SHA-256 `CA16072C5E9FC61E78AFB212567A2661952E9F32469B672503E914E6357DFB96`（未安装到手机，取代上一条 SHA `3DAABB71…`）。
- 仍未完成：02 多角色同框独立提示词编辑、指定插图作参考图入口、删除单条造型；03 画风预设/章节状态/单张覆盖三层在真实生图合成中的完全接线、逐标签下钻条目详情；04 蒙版绘制 UI 与运行时 mask 调用、Vibe/参考图选择入口、权重编辑 UI；06 长按轻量修改菜单、双击正文空白配图、查看器保存/分享按钮；07 LLM 推理型 `AI_INFERRED` 提取（当前为离线规则 `NOVEL_TEXT`）；08 便携包恢复导入、封面扉页/章节标题插画、重分章迁移、批量替换版本、JPEG/PNG 选择与体积预估；未跑全量单测、未真机。
- 起床后测试建议：安装新 APK（保留数据）→ 阅读页插图快速面板切换 6 种展示方式（纯文字隐藏插图）→ 点章节插图看编辑弹窗：设为封面 / 全屏查看本章插图 → 智绘中心「角色」分区看造型时间线、新增造型、编辑别名与「角色 DNA 一致性」合并建议 → 视觉记忆点「从章节提取」→ 世界书分区看简易/专家规则面板、变量编辑与冲突检测 → 书籍详情导出弹窗填章节范围导出 EPUB。第一、二批其余测试顺序沿用上一节。

## 当前状态（2026-12-17 01:20 · 夜间按构想推进第一批功能；编译/定向单测/APK 通过；未真机、未提交）

- 用户指令：按「插画小说阅读器」构想推进，不做真机测试，先基本跑通功能，起床后再测试。工作树 `MoRead-worktrees/novelai-worldbook`，分支 `feature/novelai-worldbook-rebuild`，HEAD `c5089f7`；**未 git commit/push**，既有未提交改动保留。
- 详细改动、文件清单、测试与未完成边界：`docs/design/vision-20261217-overnight-progress.md`。要点：
  - 01：新增六段式「智绘阅读」初始化向导（`IllustrationCenterSetupWizard.kt`，每本书首次进中心自动弹，`VisionSetupStore` 记录 `files/nai-vision/setup-v1.json`；保存 `IllustrationAutomationPolicy` + 导演预设 + `scheduleBook`）；设置页新增「智绘阅读」卡片与「重新配置」按钮。
  - 05：`IllustrationAutomationWorker` 条件不满足时改为 `Result.retry()`（不再写 PAUSED 永久卡「排队中」）；`ReaderViewModel` 保存策略后及向导保存后补 `scheduleBook`。真机后台/锁屏/小米电池策略未验证。
  - 07：新增视觉记忆子系统（`core/illustration/vision/VisionMemory.kt`：四类档案/三来源/参考图路径/章节范围/锁定/JSON 存储；`NovelAiIllustrationRuntime.augmentedLore` 命中正文的记忆 → LoreEntry 注入 lore 快照与来源追踪；中心「角色」分区末尾记忆卡片/编辑弹窗；`VisionMemoryViewModel`）。当前仅手动维护，无 AI 自动提取。
  - 03：中心镜头详情新增「提示词来源」卡片（修复发现 B，展示类型/标签/字段/摘要）。
  - 04：`ImageRequest.mask` + `NovelAiImageClient` `action=infill` 载荷支持（仅官方端点、需 img2img 单图；蒙版 UI 未做）。
  - 08：`BookExportCoordinator.exportEpub(..., chapterRange: IntRange? = null)` 按章范围导出 API（导出 UI 范围控件未加）。
  - 顺带修复：发现 A（生成页默认勾选竞态：`autoSelected` + effect key 增 `state.busy`）；B10（单镜/生成所选改走 `confirmGeneration` 二次确认弹窗）。
- 验证：`:app:compileDebugKotlin` / `:app:compileDebugUnitTestKotlin` 通过；定向单测 `VisionMemoryTest`（7）、`NovelAiInpaintPayloadTest`（3）、`IllustrationCenterViewModelTest` 通过；`:app:assemblePerformance` 成功（4m14s）。
- 新 APK：`app/build/outputs/apk/performance/app-performance.apk`，2026-12-17 01:16:52，28,366,095 字节，SHA-256 `3DAABB71774B2D53EC436DB6BFB171BF42F0C78C8877BC555ECD6A2A5221DEFE`（未安装到手机）。
- 未完成：02 造型时间线编辑/别名合并/冲突检测；03 六层规则分层、简易/专家双模式、变量解析、冲突检查；04 蒙版绘制 UI、Vibe Transfer、参考图中心入口、权重/参数预设；06 阅读页插图展示方式、查看器保存/设封面/分享、长按修改菜单、双击空白配图（`ReaderIllustrationViewer` 仍未接入阅读页）；08 便携包导入恢复、封面/扉页/章节标题插画、批量替换、格式与体积预估；未跑全量单测、未真机测试。
- 起床后建议测试顺序：安装新 performance APK（保留数据）→ 打开一本书的智绘中心看初始化向导（点「稍后再说」本次不再弹）→ 向导选模式/密度/额度 → 确认后看设置页「智绘阅读」卡片与「重新配置」→ 角色分区末尾「视觉记忆」新增一条场景记忆（如 咖啡厅/暖黄色灯光）→ 生成一镜后查看镜头详情「提示词来源」是否出现 `视觉记忆·咖啡厅` → 生成前是否出现二次确认 → 阅读页查看章节任务是否不再卡「排队中」。

## 当前状态（2026-12-17 00:40 · 接手真机验收：审核 → 生成 → 采用 → 重启持久化全链路通过；2 处 UI 问题）

- 设备 `6e2aaa98` 在线；已装包与本地最新构建一致（`app/build/outputs/apk/performance/app-performance.apk`，SHA-256 `CB70BF75CCB2DABF7DA0C67988130A7695F9E6D8E74AEBE3FFBCD4A4A8125DD4`，1.29.0/vc126）。本轮只做真机验收，未改代码、未跑 Gradle、未提交/推送。
- 续接上一轮：镜头 2 详情「确认审核这些发送字段」→ 已审核；审核页「通过审核」镜头 1 → 已通过 2、待审核 0 → 自动进入「4 生成」。
- **发现 A（小 bug）**：自动进入生成页时默认勾选为空：显示「生成所选 · 0 镜共 0 张」、两镜复选框未勾选（可点、未禁用）。原因：`IllustrationCenterCreateSection.kt:148` 的 `LaunchedEffect(stage, session?.id)` 在 `approve` 的 `busy=true` 窗口内触发，`uiShots.canGenerate` 全为 false → `selectedShotIds` 置空；`busy` 恢复后 key 未变不重跑。手动勾选 2 镜后按钮变为「生成所选 · 2 镜共 2 张」。
- **发现 B（UI 缺口）**：`IllustrationCenterShotDetail.kt` 不渲染 `shot.promptSources`（映射层 `toIllustrationUi` 已填充），「冻结提示词来源」区只在旧 host 页 `IllustrationShotPage.kt:149` 存在、当前流程不可达；真机滚动整个详情页无该区块 → 仍无法从 UI 核对常驻设定条目/导演预设来源；与设计稿 §3「实际展示 director preset、命中蓝灯/绿灯条目」不符。
- 生成：点「生成所选」**无二次费用确认弹窗**（B10 仍在），直接「正在生成…」，两镜「生成中」，底栏「暂停后续镜头」；约 10 秒两镜各 1 张候选成功，自动进入「5 采用」。
- 采用：「统一采用（已选 2）」→ 确认弹窗（“将统一采用已选的 2 张候选，替换对应正文引用；失败项保留，不会回滚成功项。”）→ 确认 → 两镜「已采用 / 正文使用中」，统一采用变「已选 0」；图库 4 张（本次新增 2 张）。
- 持久化：`am force-stop` 重启 → 书架 → 正在阅读 → 第2章 → 生图 → 打开智绘中心 → 仍「已采用 / 正文使用中」；阅读页下一屏正文显示新采用图（标「AI 配图」）。logcat 无 FATAL/ANR。
- 其他观察：阅读页「正文配图」面板「章节任务」仍列 第 1/4/3/2 章 ·「排队中」（历史遗留）；图库卡章标「第 3 章」为 chapterIndex+1 既有显示，与标题「第2章…」不同。
- 证据：`app/build/outputs/device-test/20261217-takeover/`（截图 + UI 树，未入库）。下一步建议：修发现 A（effect key 增 busy 或在 busy 变 false 后重新初始化）、补发现 B（中心详情页加「冻结提示词来源」区并补 UI 测试）、确认是否要加生成前二次费用确认。

## 当前状态（2026-12-17 · 真机测试暂停，来源级核验待接手）

- 真机新会话分析前显示「1 条生效设定 · 导演：Tag 词组风格」；2 镜文本规划成功。最终正向提示词是逗号分隔英文标签且带 `masterpiece, best quality, very aesthetic, absurdres` 预设画质前缀；最终负向词合并预设与模型默认负面词。导演预设已在运行链路中生效。
- 设定页显示 1 条生效设定。镜头 2 详情可见最终提示词与冻结参数，连续上滑后仍未见提示词来源列表。不能区分该镜头来源列表为空还是安装包 UI 不含此区；具体世界书条目的名称/正文仍无设备端来源级证据。代码路径把常驻设定放在独立 SYSTEM 槽，冻结模型含 promptSources / loreHits。
- 导演预设真机证据：最终正向词带 masterpiece, best quality, very aesthetic, absurdres 且为英文逗号标签，支持当前 Tag 预设确实影响链路。
- 用户要求暂停测试并交由其他 AI 接手。手机停在镜头 2 详情；会话保留 2 镜待审核，未审核、未生图、未采用/改正文，原有正式插图不变。接手先确认安装包是否提供来源区；再查看现有会话记录或导出数据中的 promptSources / loreHits，避免重复分析。
- 本轮未运行 Gradle 测试或构建；仅完成真机文本分析及 UI 只读观察。
- 证据边界：画质前缀和负向合并是本地组装行为，不单独证明 systemPrompt 被模型遵循。此次使用内置 Tag 预设，不是附件中超长且未保存的 LLM 预设，后者本轮未验证。世界书内容级生效仍待核验。分支 feature/novelai-worldbook-rebuild / HEAD c5089f7；本轮未改应用代码、未提交/推送，既有未提交改动保留。

## 当前状态（2026-12-16 · FilmMaster 条目重启持久化确认）

- 工作树 `MoRead-worktrees/novelai-worldbook`，分支 `feature/novelai-worldbook-rebuild`，HEAD `c5089f7`；本轮未提交/推送，保留既有工作区改动。
- 继续真机检查发现本书已有 1 条「电影大师 DNA · 精简视觉规则」（蓝灯、本书），内容不是新建的 353 字短版。未覆盖或重复导入。
- 对应用执行 `am force-stop` 并重新启动后，该设定仍存在且正文完整可读；持久化验证通过。未调用文本分析或生图。
- 新短版 JSON 仍在下载目录及手机 `/sdcard/Download/`，未导入；注意它与手机已保存条目并非同一份内容。

## 当前状态（2026-12-16 · FilmMaster 静态精简版真机预览通过）

- 分支 `feature/novelai-worldbook-rebuild`，HEAD `c5089f7`；工作区原有大量未提交改动均保留，本轮未提交/推送。
- 新增 `FilmMaster_DNA_精简视觉设定集.json`（1 条、正文 353 字符），只提取静态人物一致性/当前状态优先级/构图与提示词清理规则；TavernHelper/EJS、JSON Patch、动态 DNA、成人模板均未执行或移植。
- JSON 结构和禁用内容检查通过；文件已复制到下载目录并传到手机。手机导入预览显示 1/1 条、正文可读；未点击最终导入，手机设定数据保持原样。
- 未跑 Gradle 测试或构建；本轮验证限于 JSON 和真机导入预览。下一步可由用户决定是否在应用实际导入，原附件仍保留。

## 当前状态（2026-12-16 · ST 导入故障已修复）

- 工作树 MoRead-worktrees/novelai-worldbook，分支 feature/novelai-worldbook-rebuild，HEAD c5089f7；保留既有未提交改动，本轮未提交、未 Git 推送。真机 6e2aaa98 已覆盖安装最新 performance APK，应用数据保留。
- Android ICU 拒绝两导入器宏正则中的裸右花括号，导致对象初始化失败。两处现已显式转义；新增 StImportAndroidRuntimeTest。设备侧回归修复前复现 PatternSyntaxException，修复后 Android 17 通过；定向 JVM 导入测试修复后通过。
- 性能包构建成功，真机覆盖安装成功；SHA-256 CB70BF75CCB2DABF7DA0C67988130A7695F9E6D8E74AEBE3FFBCD4A4A8125DD4。
- 实际附件仅预览、未保存：FilmMaster_DNA_Manager_V37_TavernHelper.json 是 type=script 的 TavernHelper 脚本包，没有 entries，界面显示“未找到 entries 世界书条目”；st_chatu8_test_context_大乘初期—正文文生图.json 超过 12,000 字提示词上限，界面正确拒绝且未截断。
- 临时诊断日志已清理，日志没有附件正文；手机已有设定与应用数据保持不变。KEY 切换显示问题未处理。
- 后续：用户在来源侧精简 LLM 预设后再测；若继续支持电影大师文件，先分析静态 JSON schema 并定义安全提取映射，不执行脚本。方案 Key 切换仍需独立排查。

## 历史状态（2026-12-16 17:40 · 阶段一真机核心链路通过，真机测试已停止）

- 工作树 `MoRead-worktrees/novelai-worldbook`，分支 `feature/novelai-worldbook-rebuild`，HEAD `c5089f7`；未提交、未 Git 推送；工作区保留全部既有改动，未 reset/clean。
- 方案阻断已修：`NovelAiIllustrationViewModel.refresh()` 采用「会话绑定方案 → 当前生效 NovelAI 方案 → 当前已选方案 → 列表首项」优先级；创作页切回 `创作` tab 会刷新。`ChapterIllustrationViewModelTest` 5/5 通过；未跑全量回归。
- APK：`app/build/outputs/apk/performance/app-performance.apk`，17:32:59 构建，28,294,395 字节，SHA-256 `CF7F7FAEBE644671A858A5E7E7FBF24A1873B93B7AFCB992172186B7D4625625`；17:33:09 覆盖安装成功（`Success`），数据保留。
- 真机通过项：旧「世界书」入口消失；视觉设定集增删改/启停/重启持久化通过（测试条目 `Rain` 已清理）；导演预设切换/跟随模型/编辑校验通过；创作页实际显示 `NovelAI 2 · nai-diffusion-4-5-full`，设置页显示当前方案 `NovelAI 2` 且 `API Key · 已配置 Key`。
- 真机核心链路：本书第 2 章选 2 镜并同时准备提示词 → 真实文本分析成功、2 镜待审核 → 全部通过 → 真实 NovelAI 生图成功、2 张候选图 → 二次确认统一采用 → 2 镜均“已采用 / 正文使用中”。`am force-stop` 后重进同一书智绘中心，采用状态仍保留。测试期间日志未见 `FATAL EXCEPTION`。已产生真实文本/生图调用，采用结果保留在测试书第 2 章，未清理。
- 仍未解决：用户反馈的“以前保存的 Key 在切换方案后像消失”仅记录、未修复；本次测试中 `NovelAI 2` 的 Key 显示正常。需要后续核查 `ImageApiSettingsStore` 方案切换、`apiKeyAlias` 隔离与旧 Key 迁移，明确是每方案独立 Key 还是迁移策略。
- 验证边界：performance 包不可调试，未直接读取私有 `worldbooks.json` / `sessions-v1.json`；用户提供的两份 ST 文件未导入。测试截图/XML 保持在 `app/build/outputs/`，未入库。
- 阶段一时用户要求停止真机测试；后续阶段二开发不恢复手机测试。

## 历史状态（2026-12-16 17:06 · 阶段一已完成本地验证，待真机复验）

- 工作树 `MoRead-worktrees/novelai-worldbook`，分支 `feature/novelai-worldbook-rebuild`，HEAD `c5089f7`；未提交、未推送。工作区同时保留上一轮与本轮改动，禁止 reset/clean。
- 阶段一「世界书下线 + 视觉设定集 + LLM 导演预设」已完成本地实现：旧世界书功能/界面/旧测试已删除，新设定集与导演预设的数据、匹配、持久化、单 prompt 管线、中英界面和编辑弹窗已接通。旧 `worldbooks.json` / `sessions-v1.json` 静置不读、不删、不迁移。
- 验证：`IllustrationCenterLoreDialogsTest` 2 项新增；合并 23 个定向测试类 **115 项全部通过、0 失败/跳过**（单 fork）。`:app:assemblePerformance` 成功（3m35s）；`git diff --check` 通过。
- APK：`app/build/outputs/apk/performance/app-performance.apk`（2026-12-16 17:06:04，28,294,395 字节，SHA-256 `13C733E8B7FE747797207AE332DB4B8588DB82AA26D444270AAB343D77830569`）。包名 `com.mozhi.reader.novelai`，1.29.0/vc126，v2 签名验证通过。
- 手机 `6e2aaa98` 在线，但本轮未安装、未真机复验、未调用真实付费服务；未跑全量回归。阶段二/三尚未开始，须在阶段一真机确认后再进入阶段二。
- 下一步：安装最新 APK（保留数据）→ 真机检查旧世界书入口/文案消失、设定集增删改与启停、导演预设切换/编辑、选段/整章 → 审核 → 生成 → 采用；确认旧数据仍静置后再做阶段二 ST 导入。

## 历史状态（2026-12-16 14:50 · 接手执行 NAI-01..11，编译/定向测试/新 APK 已过，待装机复验）

- 分支 `feature/novelai-worldbook-rebuild`，HEAD 仍 `c5089f7`（未提交、未推送，禁止 reset/clean）。接手时工作区有上一轮未编译改动：已修 3 处编译错误（`NovelAiSessionPlanner` 缺 `decodeFromJsonElement` import；`IllustrationAutomationScheduler.availabilityIssue` 改 internal；`ChapterPlanDialogTest` 的 onStart lambda 签名），并修正 `IllustrationCenterWarningsTest` 错误 import。
- 任务卡状态（全部 11 张）：NAI-01/02/03/04/05/06/07/09 已有上一轮实现，本轮补齐测试修复并验证；**NAI-08 新增 `docs/design/st-llm-preset-compatibility-20261216.md`**（推荐方案 C：短 JSON 合约 + 一次有界英文整理，不做 ST 预设导入）；**NAI-10 新实现**（`FrozenPrompt.draft`；`freezeWithSingleEnglishRewrite` 最多一次英文整理；失败保留中文草稿可编辑、审核/生成前仍被英文校验拦截；编辑成英文后清 draft；随会话文件持久化、配置变化失效；UI 草稿提示 + `canReview=false`；新增 `IllustrationPromptDraftRecoveryTest` 6 项）；**NAI-11 新实现**（世界书文件名单行省略 + 规则数/挂载副标题 + 已/未挂载徽标 + 折叠摘要滤分隔线；`worldbook_badge_*`/`worldbook_card_subtitle` 中英资源；测试 3 项）。
- 顺手修正：`frozenPromptTagsKeep...` 夹具重复 tag（`blurry` 与默认负面词重复 → 改 `extra fingers`），并修 `freezePromptSources` 无 baseRecipe 时把字段误记为手动控件的归因；`ReaderIllustrationTaskNavigationTest` 加 zh-rCN qualifier；`ChapterPlanDialogTest`/`WorldbookScreenTest` 断言前补滚动。
- 验证：12 个定向测试类 **80 项全过、0 失败**（NaiSessionPlanner 16、Gateway 4、Runner 10、Wire 1、ChapterScenePicker 12、PromptDraftRecovery 6、UiMapper 8、WorldbookScreen 11、ChapterPlanDialog 3、CenterWarnings 3、AutomationAvailability 5、TaskNavigation 1；2026-12-16 14:42，--max-workers=2）。**未跑全量回归**。`ReaderCharacterLibraryTest` 10/11：`immediateAnalysisCheckExplainsWhenAutomaticAnalysisIsDisabled` 单独跑通过、类内带前序用例必超时 10s（探针证明 coordinator 正常、卡在 ViewModel checkAnalysis 协程，原因未查明，未改断言/未加超时）。
- APK：`app/build/outputs/apk/performance/app-performance.apk`（2026-12-16 14:49:22，28,304,747 字节，SHA-256 `E678E2DCF3283F40A6B0D46F83361B23A187F7C1DEFCF54A07052000B0B5F97D`）。14:51 覆盖安装成功（数据保留）；15:04–15:16 真机全链路跑通（见下）。Key 来自主人 KeyNest 的第三方中转 `https://api.cunzaijiang.cn/v1`，**密钥未写入仓库**。
- 真机复验（15:16）：旧方案「官方地址 + 第三方 Key」导致 HTTP 401（记 A6：401 应标 FAILED 而非「未知」）；改接口地址为第三方中转并重填 Key 后新建会话：本章智能配图 2 镜 → 分镜 → 两镜待审核（英文提示词）→ 全部通过 → 生成所选 2 镜 ×1 → 两张候选图成功 → 二次确认统一采用 → 两镜「已采用/正文使用中」→ 图库 2 张正式图。另记 B10（生成所选无二次费用确认）、B11（失败后已审核镜头显示未开始）、B12（配置变更后 UNKNOWN 镜头重试因指纹不匹配失败，审核阶段无「更新会话快照」入口）。反馈文档 F/G 节有截图与细节。
- 下一步：①真机测导出（EPUB / 画册 ZIP / 便携包）与阅读页插图显示；②查 `ReaderCharacterLibraryTest` 顺序相关超时；③补 M3/M4 缺口（视觉记忆、图生图/局部重绘、便携包导入恢复）；④功能变化后重建 APK 并更新文档。

## 当前状态（2026-12-16 · 真机反馈处理中，切换执行工具）

- 分支 `feature/novelai-worldbook-rebuild`，HEAD `c5089f7`；工作区有大量未提交改动，原版与其它 worktree 不动。
- M1/M2 主路径已实现；M3 已有角色/服装时间线、世界书映射、角色参考/Vibe 会话接线，但完整视觉记忆、图生图/局部重绘未完成；M4 已有便携配置导出与 EPUB/画册，导入恢复未完成。
- 真机阻塞集中在 NovelAI 前置文本规划：Gemini 选景响应解析、分镜 `center` 对象/数组/缺省兼容、中文提示词校验与编辑。已直接修改 Planner 与测试夹具，但**尚未编译或测试**。问题清单见 `docs/handoffs/device-test-issues-for-dev-20261216.md`。
- 最近证据是在该 Planner 改动前：定向 103 项中 102 通过、1 失败；旧全量 3377 项中 6 项基线失败。当前没有新的构建或 APK，旧 Performance 包早于当前改动。
- 后续执行交给 CodeBuddy/豆包 CLI 的独立任务卡，总控负责审查、整合和验收。本机 CLI 已安装，但尚未实际派发任务或验证账号模型。
- 下一步：派发真机阻塞修复并编译验证当前 Planner 改动；补完 M3/M4 缺口；功能完成后跑必要定向测试、构建最新 APK。未做真机安装或真实付费服务验证。

> **[2026-12-16 待开发处理] 真机测试问题汇总**：见 `docs/handoffs/device-test-issues-for-dev-20261216.md`（阻塞项 A3/A4/A5：选景解析、分镜 center 格式、分镜英文校验；含用户判断：规划提示词约束不够 / 缺翻译。逐条记录 `docs/handoffs/device-test-20261216-feedback.md`，ST 预设材料 `docs/handoffs/st-llm-preset-import-request.md`）。

## 当前状态（2026-12-15 · 整章配图快捷流验证中）

- 分支 `feature/novelai-worldbook-rebuild`，HEAD `f5ba94c`；原版工作树未改。正文无选段整章配图、已读范围选景（最多 2/5/10 镜）、可编辑分镜/提示词准备、按真实缺失数确认的一键补画已实现。
- APK：`dist/verification/nai-chapter-flow-20261215/MoRead-NAI-Chapter-Flow-1.29.0.apk`，SHA-256 `DEA31A27C1C1BA61E500BFB9D369FD721ECE73FC616ABD9CEAE1B1C638F8420E`。未安装、发布或调用真实收费服务。
- `ChapterIllustrationViewModelTest` 夹具改用 Mock 世界书仓库移除无关磁盘 IO；整类通过。扩展单进程回归 **33 套 132 项通过、0 失败/错误/跳过**，包含真实 NovelAI 客户端经本地合成 HTTP 响应、Room 会话和正式图库采用的链路测试。4 fork 并发时曾偶发 10 秒等待超时，单进程下通过，仍需在后续全量运行留意。
- 测试修复已提交 `478202e`（前一功能检查点 `7c932f8`）；本轮未改生产代码，APK 哈希不变。下一步是用户真机验证整章已读边界、费用确认和补画恢复；长章节仍为单次模型请求，有上下文限制；仅 NovelAI，不适配 ComfyUI。
- 本地检查点提交后未推送；不得清理或重置。历史全量回归另有 5 项旧失败、19 项跳过。

## 当前状态（2026-12-15 · 智绘三路整合与实验 APK 已交付）

- 本工作树为 `MoRead-worktrees/novelai-worldbook`，分支 `feature/novelai-worldbook-rebuild`，HEAD `f5ba94cf1930be57cd8f69f937891039b8b7061c`。A/B/C 已交付文件按各自明确路径复制到总控；所有整合保持未提交。原版主目录和三路来源工作树未改。
- 世界书导入/挂载/阶段与变量预览、真实角色/外貌/本场服装、原文离散选段、NovelAI 原生方案与生成会话已接到纸墨宿主页。新增独立纯角色/服装档案页，不引入旧生图面板。正式采用沿用已有图库与正文引用；全应用真实生图经过同一串行门。
- 分镜先显式付费文本分析，再审核冻结的发送字段，再串行生成候选和显式采用；多镜头和重画历史分开保存。配置变化使审核失效。未知生成结果不能自动重发；采用中断使用正式图库与正文引用核对，匹配为空保留记录。
- 目标模式已激活，本对话夜间接手自动化已删除以避免重复。后续只按 [冻结契约](plans/nai-parallel/CONTRACT.md) 完成真实验证与独立实验包，不适配 ComfyUI，不调用收费服务，不安装设备，不提交/推送/发布。
- 验证发现并修复：已审核/暂停镜头恢复条件、待采用点击忙碌竞态、待采用错误入口、角色编辑历史保护、窄屏滚动定位、角色档案直接入口和参数/配置失效展示。最终新功能定向回归 **30 套 121 项全部通过，0 失败/错误/跳过**；实际两份私人世界书附件兼容测试已执行，未复制附件内容进仓库。
- 新增真实链路集成测试通过：真实 `AiClientFactory → NovelAiImageClient → AiMediaGenerationService → Room IllustrationRepository → Gateway/SessionService`，本地 HTTP 拦截返回合成 ZIP，核对冻结字段/参数/人物坐标实际发出、候选不进正文、显式采用后替换、两次重画请求与历史切回无第三次请求、两个正式版本及配方文件仍在。文本规划使用本地测试替身，未调用真实服务。
- 最终完整回归 **613 套 3377 项：3352 通过、6 失败、19 跳过、0 错误**；`:app:assemblePerformance` 成功，整条命令因测试失败退出 1。五项旧断言与既有默认负向/规划/高级规则/设置提示行为不一致，相关旧生产和测试文件未改；另一个旧 `WorkbenchGenerationIntegrationTest` 出现 `SQLiteCantOpenDatabaseException` code 14，定向仍复现，原因未确认。不能称完整回归已通过。完整失败名称和原始证据见 [验收记录](releases/nai-experiment-20261215.md)。
- APK：`dist/verification/nai-experiment/20261215/MoRead-NovelAI-Preview-1.29.0-20261215.apk`，30,806,967 字节；SHA-256 `22D2FD994213A5A9BCCAC8AA4A6DD1B7B1B116E2A7EEB9CDF2BDC53BF319A8AA`。实际包名 `com.mozhi.reader.novelai`，1.29.0/vc126，中英文名称“墨知·智绘实验版”/“MoRead NAI Preview”；两个 Provider 均以实验包名开头，v2 Android Debug 签名验证通过。最后追加的链路测试和文档没有改生产代码，APK 无需重建。
- 实际 Compose/Robolectric 界面截图、全量与定向 JUnit、日志/退出码、包名/Provider/签名/哈希证据保存在 `dist/verification/nai-experiment/20261215/`；截图使用合成数据，不是真实手机或供应商成图。治理检查仅报既有 `ImageStudioVisualTest.kt` 564 行超过基线 524，本任务未改此文件；差异空白检查通过。
- 未做实体安装/长期后台/真实付费文本与生图；独立包首次是空书库和独立凭据，不能把静态包隔离检查当作实体共存验收。世界书需要手动阶段映射，不执行 Tavern JS。自动整章拆镜、跨章 DNA、EPUB、封面和参考图/Vibe 属于冻结后置范围。
- 本轮达到本地实验包可交付状态，全部实现与文档仍未提交，未推送、发布或安装。下一步请按验收记录完成短书两镜头试用，优先依据真实反馈修复安装/交互阻塞、旧工作台 SQLite 问题和恢复体验；没有新证据时不继续堆功能。后文为旧主分支历史，不能替代本次验证结果。
- 续轮恢复验收：真实 NovelAI 链路用例改为磁盘 Room 数据库，关闭并重开数据库、重建会话仓库后，正式图片、两个历史版本、配方和阅读授权位置仍在；恢复没有新增请求。另模拟持久化的 REQUESTING 状态，重建服务后变为 UNKNOWN/INTERRUPTED，禁止直接生成和重画，保留原已采用正文图，总计仍只有两次本地模拟请求。最新集中新功能回归仍为 30 套 121 项全过，证据在 `recovery-feature-validation.log`、`recovery-feature-junit/`、`recovery-feature-summary.txt`。这证明新路径的磁盘重开流程，但不证明旧工作台 SQLite 失败已经解决，也不等于真实 Android 杀进程验收；本轮仅测试/文档变化，APK 哈希不变。

---

> 用途：把本仓库当前状态完整移交给下一个 AI agent 继续开发。
> 最新核验时间：2026-12-14（生图与正文插图痛点修复及提示词链路升级完成；587套3257项全量测试、Performance构建和治理检查通过；未安装设备、未调用真实收费/NSFW模型）。
> 交接对象：具备 Android / Kotlin / Jetpack Compose 能力的编码 agent。
> 仓库根目录：`D:\1_ze zhuan yong\日用软件开发\MoRead`（路径含中文，构建/跑单测须挂载 `subst M: "D:\1_ze zhuan yong\日用软件开发\MoRead"` 或走 `scripts/gradle.ps1`）

> 治理更新（2026-12-07）：当前状态以紧接下方的最新快照及后续[治理整改记录](GOVERNANCE_REPORT-2026-12-07.md)为准；历史快照及旧交接正文中的版本、设备状态、失败清单与待办只适用于当时。旧 1.24.1 迭代计划已[归档](archive/NEXT_ITERATION_PLAN-1.24.1.md)。当前测试入口、分层与 CI 覆盖说明统一维护在[代码地图](CODE_MAP.md#8-构建与回归验证)。

---

## 最新交接快照（2026-12-14 · 1.29.0-vc126 生图与正文插图痛点修复）

- 仓库 `develop`，本轮验证时 HEAD `b41ca40`；功能主线包含 `244b164`，后续有治理拆分 `96bc91e`、场景恢复/文案修复 `c3b794e` 与交接提交 `b41ca40`。未创建分支、未推送；工作树保留提示词失败状态、正文轻量面板、插图替换/资产清理、界面回归、治理拆分和文档同步的未提交更新。
- 已完成提示词链路首要修复：新增独立 `ModelRole.IMAGE_PROMPT` 并按 `IMAGE_PROMPT → CHEAP → CHAT` 回退；任务详情展示原文、规划、正向、负向和人物提示词的长度/上限；规划失败进入恢复卡片且不进入付费生图，批量任务标记 `failed`；主/负/人物提示词按后端分别校验，不再静默裁剪。
- 既有体验改动继续保留：抠图保脸（v3 缓存及肤色保护）、中文草稿/英文发送、方案与预设独立入口、生成面板分区、调整页恢复、AI 改写防误触、正文插图重新编辑/替换/仅解除当前引用/删除资产、生成期间收起并继续阅读、阅读页恢复同一任务。进程被系统结束只提示中断，不自动重发请求。雨夜背景、舞台名牌/小像和演出设置按用户要求保持原样。
- 最终全量 `:app:testDebugUnitTest :app:assemblePerformance -PmoreadTestForks=4 --max-workers=4 --continue --console=plain` 成功（4m49s）：587套3257项，3239通过、18跳过、0失败/错误；治理检查1580个源码文件，`git -c core.safecrlf=false diff --check` 通过。单 JVM 长套件曾触发 Robolectric 原生位图回收崩溃，最终门禁使用 4 fork；后续不要以单 JVM 长套件作为唯一证据。
- 截图收尾发现规划失败时生图按钮仍可点，已改为界面直接禁用；再次全量回归和Performance构建通过，随后新增原生截图的定向回归1项通过。当前恢复截图中的按钮为禁用状态。
- 当前 Performance APK：`dist/verification/1.29.0/image-pipeline-final-20261214/image-pipeline-performance-20261214.apk`，30,559,923字节，SHA-256 `8A3B2165B66386203E5D7E4A10513F2351A0039A58845FF2779D88DC5F111688`；包名 `com.mozhi.reader`，1.29.0/vc126，APK Signature Scheme v2 使用 Android Debug 证书。已上传 `performance-latest`；重新下载远端资产后核对大小与 SHA-256 均与本地一致：[Release](https://github.com/wxz1844113521-lab/MoRead/releases/tag/performance-latest) · [APK下载](https://github.com/wxz1844113521-lab/MoRead/releases/download/performance-latest/MoRead-performance.apk)。
- [验收报告](releases/v1.29.0-image-generation-painpoints.md)；最终日志、587份JUnit、摘要、APK、签名信息和实际 Compose 截图位于 `dist/verification/1.29.0/image-pipeline-final-20261214/`。[改进计划](plans/v1.30-image-pipeline-upgrade.md)已同步完成项与后续边界。
- 未做实体手机安装/触控验收，未调用真实收费或无审查生图模型，未验证长期系统后台与进程死亡恢复；不能据此宣称真实成图比例、人物协调性或供应商长期可用性已通过。
- **后续默认构建并上传 `performance` 变体 APK**（Gradle `:app:assemblePerformance`，Release tag `performance-latest`），除非用户当轮另行指定。

## 历史交接快照（2026-12-13 · 1.29.0-vc126 演出角色资料入口）

- 仓库 `develop`，Room 43→44；本轮功能代码已提交为 `3486ee1`，尚未推送，未创建分支。
- 演出角色名牌轻点推进、长按进入舞台底部角色弹层；资料/外貌/声音复用人物档案、按章外貌和有声书音色，并通过稳定 identity 绑定。未知/歧义称呼不猜。雨夜背景、说话人名称/小像和演出设置按用户要求保留原样。
- 全量验证成功：580套3228项，3210通过、18跳过、0失败/错误；Debug/Release构建成功。治理1567文件、diff检查通过。无设备安装/触控测试，无真实服务调用。
- 最新默认交付APK为 `performance` 变体：`dist/verification/1.29.0/stage-character-performance-20261213.apk`，30,515,571字节，SHA-256 `A22B4F4EB861025EE2C2CC270BC6EE76F10D163659F874ACBD8D720C6C7BC558`，包名`com.mozhi.reader`，1.29.0/vc126，APK v2 Debug证书签名通过。GitHub Performance测试版：<https://github.com/wxz1844113521-lab/MoRead/releases/tag/performance-latest>；下载：<https://github.com/wxz1844113521-lab/MoRead/releases/download/performance-latest/MoRead-performance.apk>。远端资产大小及SHA-256与本地一致。此前Debug包仍保留在 `debug-latest`。
- [本轮验收报告](releases/v1.29.0-stage-mode-polish.md)包含实际Compose截图和验证边界。
- **后续默认构建并上传 `performance` 变体 APK**（Gradle 任务 `:app:assemblePerformance`；发布脚本默认 tag `performance-latest`、资产名 `MoRead-performance.apk`），除非用户当轮另行指定。

## 历史交接快照（2026-12-10 · 1.29.0-vc126 工作台流程连续性）

- 章节整理结果可在章节详情直接审核采用；角色资料默认保留，描述/外观独立确认，锁定外观不覆盖，接受的新外观按章节存版本。章节图片按正文位置/CG槽位替换引用并保留历史，跨章共用关系不受影响。
- 整理任务在活动队列自动入队，暂停队列不被隐式恢复；章节、任务和角色页均标注当前范围。每章预览按钮无障碍名称包含章节名。
- 生图方案与书库数据结构不变；无真实生图请求。60项工作台/路由回归、HardcodedTextRatchet2项、LocalizationParity2项通过；治理1473源码文件及diff空白检查通过。Debug APK v2签名有效。当前无设备连接。
- **当前最新包**：`dist/verification/1.29.0/workbench-flow-final-debug-20261210.apk`，64,265,079字节，SHA-256 `C850576EAD9E3A04C6AEDEFD02BC60BF087E770FEA6F68AFD7F7139EAC47F3EA`。
- [工作台流程连续性验收](releases/v1.29.0-workbench-flow-continuity.md)。上一模型拉取APK已作为历史验证阶段保留，不是当前交付包。

## 历史交接快照（2026-12-10 · 1.29.0-vc126 生图模型目录拉取修订）

- 生图设置的方案列表与主页书架动画已按前序需求完成；本轮在模型输入框旁新增“拉取模型”，使用当前方案 Base URL/API Key 请求目录，不发送生成请求。OpenAI兼容/Grok复用标准目录解析，Gemini使用原生目录请求，SD WebUI列出checkpoint；NovelAI/ComfyUI显示目录限制并保留手填。
- 模型弹窗支持搜索、选择和重试；选择复用现有草稿保存。首次拉取与重试均先保存草稿。等待写入前绑定请求意图，排空后校验方案/服务商；关闭、切换或改 Key 会使旧意图失效。底层取消会调用`Call.cancel()`并关闭响应；目录错误支持中英文。
- 10套33项新增功能定向回归通过，0失败、0错误、0跳过；完整543套3057项通过，0失败/错误、18个可选材料跳过。治理、差异空白检查及独立只读审查PASS。`:app:assembleRelease :app:assembleDebug`均成功，Debug APK v2签名有效。当前未连接设备；没有调用真实生图服务。
- **当前最新包**：`dist/verification/1.29.0/image-model-fetch-final-debug-20261210.apk`，68,637,026字节，SHA-256 `A638899D5C4A88C0B03970FAA9031CAEC05E3E722252FA21C7521C1CEA53F34A`，版本1.29.0/vc126/Room43。
- [模型拉取验收说明](releases/v1.29.0-image-model-fetch.md)。工作区保留此前Task A、多渠道分流、VN演出、右滑上一页、书架临时分组栏、生图方案列表及其他未提交功能；没有提交、推送、清理或重置。

---

## 历史交接快照（2026-12-10 · 1.29.0-vc126 标题槽位胶囊与临时分组栏）

- 生图方案列表与主页书架动画已按[验收说明](releases/v1.29.0-image-list-and-shelf-transitions.md)完成：方案列表为紧凑弹窗；分组栏占原标题槽位并做胶囊伸缩，书架按方向过渡，首尾/搜索/多选规则保留。
- 当时最终7套26项定向回归通过，治理检查、差异空白检查及APK v2签名校验成功。对应书架包已被上方模型拉取包替代；当时未连接设备。

---

## 历史交接快照（2026-12-10 · 1.29.0-vc126 生图方案列表与免勾选提交）

- 已按用户确认改为紧凑纵向方案列表：名称、服务商/模型、当前状态，点击行切换，右侧“⋮”重命名/删除；菜单不激活方案，未保存编辑处理保留。
- 工作台移除风险复选框，点击“开始生成”授权当次手动批次；后台费用策略、内容限制、多渠道路由和其他入口独立确认保留。此前Task A、VN及右滑上一页等修改继续保留，没有提交、推送、清理或重置。
- 5套38项定向测试全部通过，独立只读审查PASS，Debug构建27秒成功，APK v2 Android Debug签名有效。当前版本仍为1.29.0/vc126/Room43。
- **当时交付包（已替代）**：`dist/verification/1.29.0/image-list-no-risk-checkbox-debug-20261210.apk`，67,134,362字节，SHA-256 `8B7A89D6095C76171041160C615F231E39464DBB48A3F8D34162302BDEFEACCB`。本轮未安装设备、未调用真实生成服务。旧模拟器验收不能转用于本包。
- [本轮验收与证据](releases/v1.29.0-image-list-verification.md) · [当前发布说明](releases/v1.29.0.md)。本轮日志、JUnit、计数、签名和UI测试夹具见`dist/verification/1.29.0/image-list-*20261210*`；夹具不是真实设备或生图证据。历史供应商状态仍为两个HTTP200、签到公益站HTTP403，三个强制SFW。
- 本轮已完成，按用户后续反馈继续；不要重做历史快照待办。

---

## 历史交接快照（2026-12-08 · 1.29.0-vc126 VN 演出、去背景与章节整理）

- 当前版本仍为1.29.0/vc126/Room43，保留此前 Task A 阅读功能、单章管理、多渠道分流与工作区其他未提交修改。本轮没有提交、推送、清理或重置用户文件。
- 只参照 Cica 的小说 VN：本地2.9.1提交`f0ccb2dbf47627c79a0a24895911279f7339fef3`的演出、样式、去背景及测试。远端fetch失败，不声称已同步远端最新版本；未引入酒馆聊天、战斗或掷骰，已有AGPL声明保留。
- 去白幕按独立边缘区域识别，保护白发、浅色衣物、细小附件与白袜，半透明边缘减少白边；原图保留，不确定时回退。缓存算法v2使旧PNG/skip重新计算；立绘按alpha范围与头部留白构图，修正采样默认0的解码异常路径。
- VN满幅舞台与叠加工具栏、半透明对话层、稳定双人/宽屏三人站位、说话人突出及轻微呼吸；全屏工具栏3.2秒隐藏，48dp入口/上滑/返回键呼出，退出恢复系统栏。支持隐藏对话框赏图，首次点击恢复同一句；弹层与后台暂停自动播放。预览支持七项展示偏好，不写进度、不发送生成请求。窄屏底栏五操作，详情移至上方。
- 两个章节整理按钮现在明确排队和反馈；复用/升级待处理及运行中任务，不重复分析、不覆盖升级意图。已采用章节可起草缺失画面，采用和草案遵守当前已读范围。草案不会直接收费生图，结果继续显式采用。
- 最终22套137项受影响回归全过，0失败/0错误/0跳过；含多渠道并发与路由边界14项。修前8项有5项真实失败，已转绿。核心和UI独立只读审查PASS；最终测试54s、Debug构建33s。历史路由阶段199项与本轮重叠，不能简单相加。
- **当时交付包（已替代）**：用户更正后演出模式为右滑返回上一页。`dist/verification/1.29.0/vn-swipe-right-previous-debug-20261208.apk`，68,602,257字节，SHA-256 `E11FBF719505758CFF248A2D2ECFAFB3DA851A9787C5ECC79EEDBEB11F1EC237`，Android Debug APK v2签名有效；对应8项手势和4项资源/i18n检查通过，Debug构建成功。此方向补丁尚未安装到设备。此前`vn-polish-final-debug-20261208.apk` 68,602,245字节、SHA-256 `5CB52229B1E4A1F29F53E2BEE128CBBE1B147CA341496D1DF8BC31CC75233E4F`的模拟器交互和设备证据只适用于补丁前VN基础包。
- API35 x86_64模拟器覆盖安装、冷启动、全屏/自动隐藏/返回键呼出、赏图恢复同句、设置及退出通过；设备APK大小/哈希一致，当前进程无崩溃。2本书/10章及正文进度保留，VN预览不写进度，完整性和外键检查通过。飞行模式恢复原值0。仅模拟器连接，没有实体手机验收。
- 设备预览来自未整理章节，没有正式场景/立绘资产；有图多人演出截图是明确标注的合成Canvas夹具，不作为真实生图或抠图质量证明。当前真实服务可用性沿用生图阶段记录：虾蹬与AI生图HTTP200、签到公益站HTTP403；三个均强制SFW，本轮VN没有追加真实生成。
- [当前发布说明](releases/v1.29.0.md) · [VN修复及方向补丁验收](releases/v1.29.0-vn-polish-verification.md) · [截图来源](../dist/screenshots/1.29.0-vn/README.md) · [此前路由验证](releases/v1.29.0-image-routing-verification.md)。137项VN主回归证据以`vn-final-*20261208.*`和`vn-final-junit/`为准；方向补丁为独立12项测试和`vn-swipe-right-previous-*20261208.*`签名/校验和证据；历史`vn-timing-*`为中间诊断，不能作为最终结果。
- 本轮开发、打包和本地验收已完成；后续按用户实际反馈继续，不重做本页历史待办。实体手机触控与视觉、供应商人物成图、长期后台不在已证实范围。

---

## 历史交接快照（2026-12-08 · 1.29.0-vc126 单章管理与多渠道生图验证）

- 当前1.29.0/vc126/Room43：可点进单章管理、确认整理/重新整理、查看并编辑已采用结果；图片短名称与提示词独立，支持改名；全屏深色看图；启动维护空闲执行、旧书按需准备和异步繁简转换已实现。
- task-a阅读功能和1.29.0现有改动保留在当前工作区；本轮没有清理或覆盖其他未提交改动。
- 工作室复用旧配方时刷新当前并发开关；自动请求允许跨模型，按背景、立绘等用途池独立轮转。手动费用确认与后台自动执行分离；已排程自动请求在发网前仍检查分流撤销。NSFW 另走白名单，用户提供的三个已知服务强制仅SFW，白名单不能覆盖该限制，等价host写法也有回归。
- 队列在首次发网前保存原渠道和配置指纹；重试固定原渠道，配置变化或旧未命名绑定无法恢复时明确失败。关闭分流后可通过未改变的原配置重试。虾蹬尺寸协议在最终字段合并后转换，完整生成URL和空model正常处理。
- 最终16套路由及受影响入口测试共199项通过，0失败、0错误、0跳过；`:app:assembleDebug`成功（同轮1m3s）。修前边界回归30项有6项断言失败，修后闭合；独立只读审查PASS。三路应用内并发经真实工作台→快照→HTTP→PNG集成路径验证，外网由本地拦截器隔离。详细结果见[多渠道生图修复与验证](releases/v1.29.0-image-routing-verification.md)。
- 生图阶段修复包 `dist/verification/1.29.0/image-routing-final-debug-20261208.apk`，67,118,599字节，SHA-256 `30ABF11072B9548D87DC4514B5FC87050A0D6EDF9D578A90AF74CAE499BB4E6C`，Android Debug APK v2签名通过。API35 x86_64模拟器覆盖安装及冷启动成功，设备拉回APK核对哈希一致，当时进程未见崩溃。此包已由上方VN最终包替代；该阶段证据以`routing-final-*20261208.*`为准。
- 三个真实服务已用安全风景测试并记录无密钥配置目录：最新同批请求虾蹬HTTP200、JPEG1344×768（11.8s）；AI生图HTTP200、PNG1024×1024（14.9s），该站未遵循请求的横图尺寸；签到公益站初轮曾成功、最新轮及权限复查均HTTP403，当前不能认定可用。没有发送NSFW内容；返回图仅内存解码核验，不保留图片文件。当前ADB只识别模拟器，实体手机安装与交互验收仍待连接真机后完成。
- [发布](releases/v1.29.0.md) · [多渠道生图修复与验证](releases/v1.29.0-image-routing-verification.md) · [迁移](releases/v1.29.0-migration.md) · [已有截图](../dist/screenshots/1.29.0/README.md)。

---

## 历史交接快照（2026-12-07 17:07 · 1.28.0-vc125 独立页面与角色立绘库）

### 已实现并核验

- 当前应用`1.28.0 / versionCode125 / Room42`。本轮不改表结构，覆盖1.27.0使用原库。治理收尾已恢复 Git：本地分支为`codex/recovery-1.28.0`，以核实过的公开`origin/main` 1.6.0提交`c95ee3d`为基线，1.28.0全部现有文件及差异保留为未提交修改。缺失的1.6→1.28中间提交尚未找回，不能把基线误称为1.28发布历史。`../_research/MoRead`保留为独立旧浅克隆；当前没有推送、合并或清理该副本。
- 工作台首页为项目概览，章节、角色、画面、任务进入独立导航页，隐藏底部主导航。根页面共享ViewModel，返回保留书和章节范围。
- 角色卡改为当前立绘、确认状态、库数量和音色，隐藏外貌提示词；每角色独立立绘库汇总当前/候选/历史基础立绘/换装，支持双列完整图、大图比较、切换当前、编辑再生成和安全删除。
- 角色库按稳定characterKey匹配，切换仅允许本角色正式图，事务更新当前引用和舞台索引并协调实际章节使用；旧图/配方保留，历史清理后仍在库中。
- 任务独立页用运行中、待确认、失败、完成四格筛选；等待/暂停状态独立提示，历史按需分页，未知结果逐项确认。
- 长角色表单使用受屏幕约束的Dialog、可滚动资料区和固定操作区；角色页接入试听播放器，未确认角色从库中生成仍进入确认流程。
- 定向5套46项全过；最终全量**513套2884项，2866通过、0失败/0错误、18可选本地材料跳过**，Debug构建成功。最终日志`dist/verification/1.28.0/gradle-final.log`。
- API35离线模拟器覆盖1.27.0升级，旧书与两套阅读进度保留，Room42完整性/外键校验通过。四页进入/返回、隐藏主导航、角色库实际换图和强停重启恢复通过；旧图继续保留，普通/VN进度不变。
- 模拟器专门加入一个合成验收角色及两张透明色块立绘，仅用于本地QA。ADB同时识别实体手机，本轮未安装或改动该手机；未调用真实收费整理、生图或TTS。

### 交付

- `dist/mozhi-1.28.0-vc125-debug.apk`，63,741,663字节；SHA-256 `2F879089638A1D442BF8EA291FC09590A3890238895F5EEB0A29007C8F71D787`。APK v2 Android Debug签名有效，模拟器安装哈希与产物一致。
- 发布：`docs/releases/v1.28.0.md`；验收：`docs/releases/v1.28.0-test-report.md`；结构：`docs/WORKBENCH_PAGES_AND_PORTRAIT_LIBRARY.md`。
- 截图：`dist/screenshots/1.28.0/README.md`，区分模拟器和Robolectric原生固定数据。色块是合成测试图，不能称为真实供应商成图。
- 完整HTML报告、计数、跳过原因、Gradle日志、包信息、签名、Room42与设备证据在`dist/verification/1.28.0/`。

### 下一步

本轮开发及本地验收已完成，下一轮从用户对独立页面和角色库的实际反馈继续；不要重做旧快照任务。真实手机视觉/触控/大库体验和真实供应商费用/成图/网络恢复/长期后台尚未实测，按用户后续授权范围验证。

---

## 历史交接快照（2026-12-07 14:34 · 1.27.0-vc124 工作台完善）

### 已完成且已核验

- 当前应用 `1.27.0 / versionCode124 / Room42`，交付包为 `dist/mozhi-1.27.0-vc124-debug.apk`。覆盖1.26.0/Room41保留数据迁移；源项目没有Git仓库，继续使用现有目录，勿初始化或清理用户资料。
- 六项修正已实现：普通/剧场共享与VN独立进度；外貌状态明确且锁定仍可生图；完整看图/透明底/大图缩放比较；提示词和具体模型统一生成面板；章节/角色/未关联画面与版本使用关系；当前/待审核/处理/分页历史与安全清理。
- `GenerationDraft → GenerationRequestSnapshot` 分离。任务使用提交时具体渠道/模型/参数，重试保持原快照；渠道、配置、参考图变化时处理为暂停/阻塞，禁止静默跨模型降级。AI提示词建议需用户采用，取消面板不提交。
- 初次资产画幅按立绘竖版、背景/CG横版建议（含Gemini/Grok比例）；显式本书/类型偏好和历史配方优先保留。旧图缺失参数显示未记录。
- 图像配方独立记录已知采样、比例与参考图版本，即使关闭PNG元数据或清理任务历史仍保留。正式采用事务更新使用关系，旧图保留，多章共图不会复制文件。
- 顶部统计只覆盖仍需处理的批次，保留这些批次内完成槽位；完全终结批次进入历史。历史DAO按30条分页；暂停不撤销已发送请求，未知结果不批量重试。
- 最终全量：**513套、2874项，2856通过、0失败/0错误、18可选材料跳过**，Debug构建成功。旧基线8项失败（6项迁移链、2项旧界面断言）已修复。一个异步测试清理竞态也已修复：`BookDetailLoadingTest`在resetMain前等待viewModel Job取消完成。
- 真实客户端负载经进程内OkHttp假服务验证：编辑提示词/具体SDcheckpoint/有效尺寸/采样/seed与请求一致，候选→采用→正式PNG和配方→Room→正文显示，清理历史重开仍在。未调用真实收费整理、生图或TTS。
- API35模拟器从1.26.0实际覆盖升级；Room42完整性/外键校验正常，四页签/只读预览/VN首次选择和取消/强停重启恢复通过。普通样书章索引2偏移1462、水位2/1679不随VN改变；VN独立保存2/1473/beat85。
- 真实手机本轮未连接，仅ADB识别emulator-5554。模拟器QA关闭Wi-Fi和移动数据。复杂有图/有角色/生成面板截图来自明确标记的Robolectric固定数据。

### 交付与证据

- 发布说明：`docs/releases/v1.27.0.md`。
- 测试与迁移：`docs/releases/v1.27.0-test-report.md`、`docs/releases/v1.27.0-migration.md`。
- 流程截图：`dist/screenshots/1.27.0/README.md`，区分 `emulator/` 与 `fixtures/`。
- 可独立查阅的完整JUnit HTML、计数、跳过原因、最终Gradle日志、签名、包信息、Room42及设备证据：`dist/verification/1.27.0/`。
- 精确大小和APK SHA-256见发布说明、`dist/mozhi-1.27.0-vc124-debug.apk.sha256`及`dist/SHA256SUMS.txt`；Debug证书（CN=Android Debug），不要混淆证书哈希和APK哈希。

### 下一步

1. 本轮实现与本地验收已完成，不要重新执行旧1.25/1.26快照的“下一步”作为当前任务。
2. 手机重新连接时，按用户授权范围覆盖安装1.27.0，验证其真实历史数据、触屏缩放/候选、三种阅读进度及完整制作链路。
3. 真实供应商构图、费用、限流/网络恢复和长期后台仍未实测；实际请求前确认用户希望使用的服务和费用边界。本轮本地假服务通过不能推断真实免费或构图质量。
4. 大型角色合并、全书音频制作、自动跨模型择优和渠道测速不属于本轮已完成范围。用户另有反馈时再按实际问题迭代。

### 主要源码

- `core/library/ReadingProgressRepository.kt`；Reader/Stage/NovelVn ViewModel及导航。
- `ai/novel/NovelWorkbenchRepository.kt`、`WorkbenchGeneration.kt`、`HistoricalImageParameters.kt`。
- `feature/workbench/NovelWorkbenchScreen.kt`、`NovelWorkbenchViewModel.kt`、`WorkbenchGenerationPanel.kt`、`WorkbenchImageViewer.kt`。
- `core/database/DatabaseMigrations.kt`、`WorkbenchRefinementDao`/entities、`NovelWorkbenchDao`及Room42 schema。
- `ai/media/ImageRecipe.kt`、`AiMediaGenerationService.kt`、`ImageGenerationChannelResolver.kt`。

---

## -1. 历史交接快照（2026-12-07 03:05 · 1.25.0-vc122 多渠道并发生图）

### 当前结论
1. **多渠道并发生图已经实现**：工作台和插图批量队列均支持从多套已保存方案中筛选兼容渠道，以 2 路或 3 路并发执行多图任务；单图任务仍使用当前方案。渠道匹配覆盖模型族、人物数、参考图数、人物参考数、seed 能力和 Key 可用性，队列中的每一行按自己的 `ImageRecipe` 匹配。
2. **失败隔离与重试已经实现**：单个槽位失败不会中断其他槽位；工作台保留成功候选并允许只重试失败槽位，队列允许只重试失败行。重试绑定原渠道和原 seed；原渠道被删除或不再兼容时明确失败，不静默换渠道，也不覆盖已成功记录。
3. **无兼容渠道保护已经补齐**：启用分发但没有兼容渠道时，工作台直接显示明确错误，队列当前行标记为 `failed`；两条路径都不会回退到默认渠道或发送生图请求。
4. **本轮定向门禁通过**：13 套共 87 项，`0` 失败、`0` 错误、`0` 跳过。套件为 `IllustrationQueueTest` 15、`ImageGenerationChannelResolverTest` 5、`HardcodedTextRatchetTest` 2、`LocalizationResourceParityTest` 2、`IllustrationEmbeddingEndToEndTest` 2、`ImageApiSettingsStoreTest` 12、`PortraitCutoutTest` 8、`SpriteCutoutCacheTest` 4、`ShelfGroupNavigationTest` 3、`TabletBookshelfVisualTest` 10、`ImageStudioGenerationStateTest` 12、`EmbeddedArtLayoutTest` 8、`NovelOverlayRenderingTest` 4。
5. **完整回归结果**：共 `2828` 项，`2802` 通过、`8` 失败、`18` 跳过。8 项失败均为既有基线：6 项旧 Room 迁移测试、2 项旧 `ImageStudioVisualTest` 视觉断言；未发现由多渠道改动引入的新失败指纹。
6. **构建产物已校验**：`dist/mozhi-1.25.0-vc122-debug.apk`，`66,013,505` 字节，SHA-256 `809CE2F2F47875793CBC1DFFA2C54DD8810E22DAA5494249E1ADD4013670B446`；`versionName=1.25.0`、`versionCode=122`、Room schema `40`、`targetSdk=37`，APK v2 签名有效且证书为 `CN=Android Debug`。
7. **模拟器安装与冷启动已验证，真实手机仍未识别**：同一 APK 已在 `KeyNest_API35` 模拟器覆盖安装成功，读取到 `versionName=1.25.0`、`versionCode=122`、`minSdk=26`、`targetSdk=37`；`MainActivity` 冷启动后保持前台，进程正常，`AndroidRuntime:E` 和 crash buffer 均为空。首屏截图存于 `dist/screenshots/launch-1.25.0-emulator.png`。最终验收时 `adb devices -l` 仍只识别 `emulator-5554`，没有真实手机，因此真机观感、USB 推送安装和手机端网络/扣费体验仍未验证。
8. **书架横滑切组已在模拟器实际操作**：创建 `TestGroupA`、`TestGroupB` 后，网格按「全部 → 未分组 → TestGroupA → TestGroupB」向左逐组切换，向右可逆序返回；到达首尾后继续滑动仍停在边界。列表模式也完成实际切换。搜索输入 `test` 后横滑不会切组；进入「选择书籍」多选后横滑同样不会切组。证据为 `dist/screenshots/bookshelf-list-swipe-1.25.0-emulator.png` 和 `dist/screenshots/bookshelf-grid-swipe-1.25.0-emulator.png`，哈希已登记到 `dist/SHA256SUMS.txt`。

### 下一步任务
1. 模拟器安装、冷启动、前台进程、版本和崩溃检查已通过；真实手机重新被 ADB 识别后，仍需执行 `adb install -r dist/mozhi-1.25.0-vc122-debug.apk`，再启动 `com.mozhi.reader/.MainActivity` 并检查 `AndroidRuntime:E`。
2. 让用户在设置页勾选至少两套兼容方案，开启 2/3 路并发生成，确认多图任务确实缩短总耗时，并观察供应商限流、失败隔离和费用确认。
3. 真机复测正文选区生图 → 保留 → 正文插图 → 离开章节再进入，以及 AI 标签避让、人物立绘透明边缘、书架列表/网格横滑切组；书架逻辑虽已在模拟器完成列表、网格、首尾边界、搜索和多选保护验收，仍需确认真实触屏手感。
4. 真实渠道并发、供应商限流、真实成图、实际扣费和真机观感仍未验证；不要根据本地假服务或单元测试推断这些结果。

### 核心源码
- `app/src/main/java/com/mozhi/reader/ai/media/IllustrationQueue.kt`
- `app/src/main/java/com/mozhi/reader/ai/media/ImageGenerationChannelResolver.kt`
- `app/src/main/java/com/mozhi/reader/feature/illustration/ImageStudioViewModel.kt`
- `app/src/main/java/com/mozhi/reader/feature/illustration/ImageGenerationState.kt`
- `app/src/main/java/com/mozhi/reader/core/media/ImageApiSettingsStore.kt`

---

## -1a. 历史交接快照（2026-12-06 21:57 · 1.24.1-vc121 + 绘画/语音 UI 重排）

### 本轮新增完成并核实（21:38 → 21:57）
1. **全局「绘画助手工坊」四页签整合（`feature/illustration/DrawingWorkshopScreen.kt`）**：
   - 将原分散在 `书籍插图` 10 个横滑页签里的全局能力抽离重排为 4 个等宽无裁切主页签：**`素材管理`**（内含二级分段：`素材条目` / `宏规则` / `提示词通道`）、**`词库与模板`**（内含二级分段：`词库分片` / `自定义词条` / `画风模板`）、**`预设包`**、**`接口与存储`**（直接嵌入统一的多方案 `ImageGenSettingsContent` 与 `StorageQualitySection`，保留底栏保存与 IME 行为）；Tabs 1–3 底部常驻当前 API 状态条，点击可直达第 4 页签。
   - 紧凑重绘 `MaterialCard`（`StudioAssetsPage.kt`）：缩略图、分类/作用域标签、收藏/编辑/删除图标按钮和底部「复制提示词」/「应用到提示词」收拢进紧凑行，大幅提升单屏展示密度；在 `ImageStudioViewModel.enter(bookId = 0L, ...)` 中支持无书籍上下文的全局工坊模式，新建全局素材写入 `bookId = null` 全书共享。
2. **「AI 与伴读」入口精简 & 路由收口（`SettingsScreen.kt`、`MoReadApp.kt`、`TabletSettingsNavigation.kt`）**：
   - 移除 `AiAndCompanionSettingsScreen` 下多余的「音色库」行（`语音朗读` 顶栏已有「音色库」与「缓存」快捷入口）。
   - 将原「语音与图像 → 生图 API」替换为「绘画与生图 → **绘画助手工坊**」（跳转 `drawing-workshop?tab=materials`）；原 `image-gen-settings` 及阅读页 / 视觉小说等「配置生图 API」深链均直达统一工坊的 Tab 4（`DrawingWorkshopTab.API`）。
3. **「书籍插图」四页签瘦身（`StudioWorkbenchPage.kt`、`ImageStudio.kt`）**：
   - 顶部页签条收敛为与单本书强相关的 4 个等宽页签（`作品` / `人物` / `画风` / `队列`），不再横向溢出裁切；顶栏保留调色盘（直达工坊素材）和调节滑块（直达工坊 API）快捷键。
4. **「语音朗读」设置页卡片化美化（`TtsSettingsScreen.kt`、`TtsTuningSections.kt`）**：
   - 顶栏「音色库 / 缓存」胶囊化并增加分割线；正文按 `MoReadSection` 分组卡片重构为「引擎模式」「系统引擎与音色 / AI 语音连接」「语速与声音风格」「朗读」「合成」「缓存」「试听与重置」，统一圆角输入框与滑块间距。

### 本轮核验产物与测试
- **定向单元 / UI 测试 7 套共 27 项全部通过（0 失败、0 错误、0 跳过）**：
  - `ImageApiSettingsStoreTest`（5/5）、`PromptChannelsAndMacroFlowTest`（5/5）、`DrawingWorkshopScreenTest`（1/1）、`StyleEditorViewModelTest`（7/7）、`ImageGenSettingsImeTest`（1/1）、`TabletSettingsVisualTest`（3/3）、`TtsSettingsSwitchTest`（5/5）。
  - 注：首次全套试跑时 `HardcodedTextRatchetTest`（针对未更新基线的历史 `1.24.1` 文件）及 `ImageStudioVisualTest` 中 2 项既有历史断言（`workbench-detail` 点击响应与 `lexicon-open-custom` 存在性）未改基线测试文件。
- **APK 产物**：`dist/mozhi-1.24.1-vc121-debug.apk`（`64,785,321` 字节，SHA-256 `93BB540727F45997A332DF1E402A9E417477472D773C044789CED45AF8147BEA`）。
- **真机验证（`6e2aaa98`）**：`adb install -r` 成功，冷启动 `com.mozhi.reader/.MainActivity` PID `11081` 正常，`AndroidRuntime:E` 无崩溃日志。

---

## -1b. 历史交接快照（2026-12-06 21:01 · 1.24.1-vc121）

### 下一步任务
**等用户真机验收后续修复反馈**。已安装到 `6e2aaa98`（`25102RKBEC`），本轮 APK 与启动检查完成。请让用户在应用内逐项确认：
1. 打开一本书，在正文长按选区 →「生图」→ 生成完成后点「保留」，确认工作台返回阅读页，并在选区附近看到插图；翻页或离开章节后再返回，确认图片仍显示。
2. 查看小说模式的说话人/表情与地点/时间标签，确认有足够留白时出现、没有留白时不会盖住正文；用户可独立切换叠加层确认开关行为。
3. 书架从「全部」向左滑进入「未分组」，继续向左逐组前进、向右返回；分别在列表与网格确认，切换搜索或多选时手势不误触。
4. 若结果仍有问题，记录具体书籍/章节、屏幕位置、当前分组或复现动作后继续定位；不需要重做已通过的构建和测试。

### 本轮已完成并核实
- **生图 API 设置页键盘布局**：键盘 inset 只应用一次，表单可滚到各参数，保存栏保持在键盘上方；Compose / Robolectric 回归已验证 360dp IME 与 24dp 导航栏的 336dp 净缩减。
- **正文标签覆盖文字**：`PageBitmapRenderer` 原来把 AI 讲述者和地点/时间标签绘进文字行。标签现在只占正文行外留白；页首无空间就隐藏，地点锚点按行中点还原到行顶。原有 `novelOverlay` 开关正确工作，本轮未改其逻辑。
- **选区生图后保留不入正文**：Studio 的未确认结果放在 `/annotations/`，此目录按约定不可见；按「保留」后现在将图片与配方侧车文件提升到书籍正式插图目录，再写 Room 记录并退出 Studio。失败时源预览保留以便重试。过去版本已保存、有章节和正文锚点的图片可在原路径继续显示。
- **书架横向切组**：列表与网格均支持左右滑动，顺序与选择器一致：全部 → 未分组 → 顶层分组及其子分组。搜索与多选时停用手势。
- 生图 API 多方案独立启用状态、每方案独立 API Key、自动唯一方案名和显式保存功能一并保留。

### 验证与产物
- 定向测试 **12 套、79 项通过；0 失败、0 错误、0 跳过**。详细列表见 `docs/releases/v1.24.1-test-report.md`。
- `:app:assembleDebug` 构建成功；`adb install -r` 覆盖安装成功；包版本 `1.24.1` / `121`；冷启动成功，前台 `com.mozhi.reader/.MainActivity`，未见新崩溃。
- APK：`dist/mozhi-1.24.1-vc121-debug.apk`，`62,905,075` 字节，SHA-256 `B27E83BCA067D3CDCAECDD3942EE45992594ECD223A453E4D427C76D67E79854`；Debug 签名。
- 启动截图：`dist/screenshots/launch-1.24.1.png`。
- Room `VERSION = 40` 保持不变；未调用真实生图 API，所以线上提供商成图尚未实测。用户验收重点是新图片真实选区插入流程。
- 发布说明：`docs/releases/v1.24.1.md`；测试报告：`docs/releases/v1.24.1-test-report.md`；测试概览和发布计划已更新。

### 项目约束
- 仓库没有 `.git`；出包仅使用 Android Debug 签名。
- Windows 中文路径下通过 `scripts/gradle.ps1` 跑 Gradle，设置 `JAVA_HOME` / Android SDK / `GRADLE_USER_HOME`，并带 `-PmoreadTestForks=1 --no-configuration-cache`。
- 不要把历史快照中的“方案重构待做”或 1.24.0 出包清单当作当前状态；它们已完成。本节为最新状态。

---

## 0. 历史交接背景（1.23.0 基线供参考）

1. **仓库里同时存在「两个版本」，必须先分清**，否则会做出错误的发布产物（详见第 1 节，这是本次交接最重要的一件事）。
2. `dist/` 里的 **1.23.0 已发布产物是干净、可复现的**；但 **源码树里还有一批 1.23.0 发布之后写入的未发布新功能**（「读小说模式」，移植自 CicaTavern，AGPL-3.0）。
3. 主源码可编译（`:app:assembleDebug` BUILD SUCCESSFUL），**但单元测试当前编译失败**，唯一阻塞点是 `TabletReaderVisualTest.kt:144` 少传 9 个参数。
4. 新功能**没有自己的版本号**（仍写着 `1.23.0` / `versionCode 119`），**也没有任何文档**。出包前必须先定版本号 + 写文档。
5. 产物**只能是 debug 签名**（无 `keystore.properties`、无 `MOREAD_RELEASE_*` 环境变量）。
6. **F 阶段（听书页「制作有声书」入口、制作页绑定进度、点句优先播成品、断点续做）已由用户明确排除，不在计划内**，不要再实现。

---

## 1. 最重要的警告：源码树存在「双状态」

这是接手时**第一件**要确认的事。做错判断会导致：把未发布的实验功能打进「已发布」的包里、或者用 1.23.0 的名字发一个内容完全不同的包。

### 状态 A —— `dist/` 里的 1.23.0：**已发布、干净、可复现**

| 项 | 值 |
|---|---|
| 产物 | `dist/mozhi-1.23.0-vc119-debug.apk` |
| 大小 | `62,316,395` 字节 |
| SHA-256 | `73c6ffff2f0da93817d07aeaab140b3a5c078ea9752864c84d611c81cfacf726`（已核实） |
| 构建时间 | 2026-12-06 07:33 |
| 内容 | **不含**状态 B 的「读小说模式」功能 |

**如何验证「不含」**：对 APK 内 dex 做字符串扫描，`NovelStageRepository` / `chapter_stage_marks` 均**不存在**。

配套文件（均已核实存在）：
- `docs/releases/v1.23.0.md`
- `docs/releases/v1.23.0-test-report.md`
- `dist/RELEASE_NOTES.md`（1.23.0 段已前插）
- `dist/TEST_REPORT.md`（1.23.0 段已前插）
- `dist/SHA256SUMS.txt`（1.23.0 的 7 条已追加，逐文件校验通过）
- `dist/screenshots/` 下 6 张 `*-1.23.0.png`：`launch-` / `version-` / `reader-interaction-` / `selection-toolbar-` / `roles-voices-` / `roles-ai-empty-`

### 状态 B —— 源码树里 1.23.0 **发布之后**（07:35 之后）写入的未发布改动

内容是「**读小说模式**」——一套章节整理 + 舞台叠加 + 补图/CG 的新功能，从 CicaTavern 移植。

**已核实的证据**：
- `app/build/outputs/apk/debug/app-debug.apk` = `65,504,640` 字节，构建于 14:18，**包含**新功能（dex 扫描确认含 `NovelStageRepository` / `chapter_stage_marks`）。
- 该 APK 与 `dist/mozhi-1.23.0-vc119-debug.apk` **内容不同**。
- `app/build.gradle.kts:47-48` 版本号**仍是** `versionCode = 119` / `versionName = "1.23.0"` —— 即新功能与已发布的 1.23.0 **共用同一个版本号**。
- `docs/MOREAD_PLAN.md` 只到**第 35 节**（1.23.0，948 行），**没有**描述这个新功能的章节；`docs/BUILD_NOTES.md` 也没有对应条目。
- `docs/releases/` 下**没有** `v1.24.0.md`（最新为 `v1.23.0.md`）。

**结论**：`dist/` 的 1.23.0 是可信发布物；源码树里的新功能是「已写完但未发版」的半成品状态。出包前必须走第 8 节的完整发版流程（定版本 → 写文档 → 重跑测试 → 出包 → 算哈希 → 追加 SHA256SUMS）。

---

## 2. 产品目标与路线决策（不要推翻）

- **产品目标（用户原话）**：以**小说阅读**为中心，**AI 作为阅读增强功能**。
- **路线决策（用户已确认）**：**扩充 MoRead**，而不是精简 CicaTavern。
- **改造接受度**：可以适度重构，只要最终体验更好。
- **用户偏好**：少提问、让他自己测、直接做完交付；最终用中文回复。
- **明确排除**：F 阶段不在计划内（见第 0 节第 6 条）。

### 已完成的功能演进（1.7.0 → 1.23.0）

`dist/` 下共 **28 个 APK**，versionCode `91 → 119`（**101 跳过**）：

```
1.7.0(91) 1.8.0(92) 1.8.1(93) 1.8.2(94) 1.9.0(95) 1.9.1(96)
1.9.2(97) 1.9.3(98) 1.10.0(99) 1.11.0(100) 1.12.1(102) 1.13.0(103)
1.14.0(104) 1.15.0(105) 1.16.0(106) 1.17.0(107) 1.18.0(108)
1.18.1(109) 1.18.2(110) 1.19.0(111) 1.19.1(112) 1.20.0(113)
1.21.0(114) 1.21.1(115) 1.22.0(116) 1.22.1(117) 1.22.2(118)
1.23.0(119)
```

### 1.23.0 已交付的 5 项（**全部已实测**，非推断）

1. 关闭「点读朗读」总开关后，正文点击**完全恢复**翻页 / 工具栏。
2. 单角色「**让 AI 帮我选音色**」。
3. 有可靠锚点的**新插图自动排入正文**。
4. 选区工具栏**所有操作可选**，且可「恢复默认布局」。
5. **减少关闭点读后的无效后台工作**。

实测记录（设备 `emulator-5554`，1080×2400）：
- 总开关关闭 + 对白过滤开启时，点含对白正文只呼出工具栏，**无朗读浮条**。
- 右边缘点击使进度从 56% → 68%。
- 角色编辑框显示「让 AI 帮我选音色」；当前无可用云端音色时给出明确错误，**不卡死、不覆盖**。
- 工具栏可把「复制」移出首排、把「解析」加入首排；「恢复默认布局」恢复划线 / 复制 / 词典 / 翻译 / 提问。
- 定向单测 4 套 13 项通过：`TapReadingSettingsTest`(5) / `SelectionToolbarItemsTest`(4) / `IllustrationEmbeddingPolicyTest`(2) / `IllustrationRepositoryTest`(2)。

---

## 3. 环境与工具链

### 3.1 ⚠️ 中文路径陷阱（必须用 `scripts/gradle.ps1`）

工作目录含中文（`D:\1_ze zhuan yong\日用软件开发\MoRead`），Gradle 在该路径下 classpath 会有编码问题。
`scripts/gradle.ps1` 会临时 `subst` 一个盘符（如 `M:`）来规避这个问题。

```powershell
# ✅ 正确
.\scripts\gradle.ps1 :app:assembleDebug --no-configuration-cache

# ❌ 错误：直接 gradlew.bat 在中文路径下会炸
.\gradlew.bat :app:assembleDebug
```

### 3.2 必需环境变量（每次新 shell 都要设）

```powershell
$env:JAVA_HOME='C:\Users\ze233\.gradle\jdks\jetbrains_s_r_o_-21-amd64-windows.2'
$env:ANDROID_HOME='D:\Android\Sdk'
$env:ANDROID_SDK_ROOT='D:\Android\Sdk'
$env:GRADLE_USER_HOME='C:\gradle-home'
Set-Location 'D:\1_ze zhuan yong\日用软件开发\MoRead'
```

### 3.3 工具链版本

| 组件 | 版本 |
|---|---|
| AGP | 9.3.0 |
| Kotlin | 2.4.10 |
| Gradle | 9.6.1 |
| Hilt | 2.60.1 |
| Room | 2.8.4 |
| Compose BOM | 2026.06.01 |
| compileSdk / targetSdk | 37 |
| minSdk | 26 |

### 3.4 adb / 模拟器

- adb：`D:\Android\Sdk\platform-tools\adb.exe`
- 设备：`emulator-5554`，屏幕 **1080×2400**
- AVD 名：`KeyNest_API35`
- **当前状态：模拟器未运行**（`adb devices` 返回空列表）。需要实测时先启动 AVD。
- 截图流程：先 `adb exec-out screencap -p > C:\tmp\moread_shots\xxx.png` 拉到 `C:\tmp\moread_shots\`，**再**复制到含中文的 `dist/` 路径（直接往中文路径写会出问题）。

### 3.5 辅助脚本

| 脚本 | 用途 |
|---|---|
| `scripts/gradle.ps1` | Gradle 包装（subst 盘符）—— **所有构建都走它** |
| `scripts/build-debug.ps1` | debug 构建快捷入口 |
| `scripts/test.ps1` | JVM 单测快捷入口；筛选与全量用法见 [代码地图](CODE_MAP.md#8-构建与回归验证) |
| `scripts/retrieval-eval.ps1` | 检索评测 |
| `tools/generate_sample_epub.py` / `tools/generate_stress_txt.py` | 测试样本生成 |

---

## 4. 标准发版流程（每次出包照抄这套）

这是仓库既定节拍，**不要自创**：

1. 改 `app/build.gradle.kts` 的 `versionCode` / `versionName`。
2. 写 `docs/releases/vX.Y.Z.md`（功能说明）+ `docs/releases/vX.Y.Z-test-report.md`（测试报告）。
3. `docs/MOREAD_PLAN.md` **追加一节**（编号连续，当前最新是第 35 节 / 1.23.0），并勾选完成项。
4. `dist/RELEASE_NOTES.md` 与 `dist/TEST_REPORT.md` **前插**新版本段（这两个文件很大，别重写）。
5. `docs/BUILD_NOTES.md` 补对应条目（构建环境、安装、截图、单测命令）。
6. 跑定向单测 → `assembleDebug` → `adb install -r` → 实机验证 → 截图。
7. 把 APK 复制到 `dist/` 并改名 `mozhi-X.Y.Z-vcNNN-debug.apk`。
8. 截图复制到 `dist/screenshots/`（命名 `xxx-1.23.0.png`）。
9. `Get-FileHash -Algorithm SHA256` → 追加到 `dist/SHA256SUMS.txt`（格式：`HASH  filename`，**两个空格**）。
10. 勾选 `docs/MOREAD_PLAN.md` 里的发布项。

### 4.1 签名现状（重要）

`app/build.gradle.kts:17-98` 有 release 签名配置，但依赖：
- `rootProject.file("keystore.properties")` —— **该文件不存在**（已核实 `Test-Path` = False）
- `MOREAD_RELEASE_*` 环境变量 —— **不存在**（已核实 env 中无 `MOREAD*`）

→ **fallback 到 debug 签名**。所有产物文件名都带 `-debug` 后缀，这是刻意的。
**在任何文档、发布说明、最终回复里都必须写明「debug 签名，不是正式 release 包」，不得冒充正式发布。**

### 4.2 版本号建议

新功能（状态 B）建议 **1.24.0 / versionCode 120**。理由：它与已发布的 1.23.0 内容完全不同，共用版本号会导致「同版本号不同内容」，用户覆盖安装时无法区分。

---

## 5. 未发布功能：「读小说模式」详述

来源：CicaTavern（AGPL-3.0）的章节整理 / 叠加标记 / 按场景人物补图 / CG 选取流程。

### 5.1 新增文件清单

**`app/src/main/java/com/mozhi/reader/core/novel/`**（7 个文件，领域模型 + 编解码）：

| 文件 | 大小 | 作用 |
|---|---|---|
| `NovelCastMarks.kt` | 1,748 | 角色名册标记（合并/规范化） |
| `NovelChapterText.kt` | 5,747 | 章节文本 → 段落结构 |
| `NovelMarkPrompt.kt` | 6,077 | 整理提示词模板 |
| `NovelMarks.kt` | 7,399 | 标记数据模型 |
| `NovelMarksCodec.kt` | 2,580 | 标记序列化 |
| `NovelMarksJson.kt` | 3,279 | JSON 编解码 |
| `NovelStagePresentation.kt` | 4,281 | 舞台呈现（给阅读层消费的只读投影） |

**`app/src/main/java/com/mozhi/reader/ai/novel/`**（2 个文件，编排层）：

| 文件 | 大小 | 作用 |
|---|---|---|
| `NovelMarkDirector.kt` | 14,679 | 导演：调 AI 做章节整理 |
| `NovelStageRepository.kt` | 30,374 | 主类：整理调度、补图、CG 选取 |

**数据库实体**：`app/src/main/java/com/mozhi/reader/core/database/entity/NovelStageEntities.kt`
- `@Entity(tableName = "chapter_stage_marks")` → `ChapterStageMarkEntity`（第 12-19 行）
- `@Entity(tableName = "stage_art_assets")` → `StageArtAssetEntity`（第 36-43 行）

### 5.2 Room schema 39 → 40（**破坏性兼容点**）

- `app/src/main/java/com/mozhi/reader/core/database/MoReadDatabase.kt:117` → `const val VERSION = 40`
- `app/src/main/java/com/mozhi/reader/core/database/DatabaseMigrations.kt:11` → `val Migration39To40 = object : Migration(39, 40) {`
- `app/schemas/com.mozhi.reader.core.database.MoReadDatabase/` 下应有 `40.json`，**出包前请确认该 schema JSON 已生成并入库**。

⚠️ 覆盖安装时 39→40 迁移必须在真机上验证过一次（见第 8 节 P2 任务）。

### 5.3 新增设置项（`core/datastore/StageSettings.kt`）

`data class StageSettings` 定义在 `StageSettings.kt:29`，新增字段位于第 93-103 行：

| 字段 | 类型 | 默认值 | 行号 |
|---|---|---|---|
| `novelOverlay` | Boolean | `true` | 93 |
| `novelMarking` | Boolean | `false` | 95 |
| `novelAhead` | Int | `1` | 97 |
| `novelParallel` | Int | `2` | 99 |
| `novelCg` | Boolean | `true` | 101 |
| `novelPregenerateArt` | Boolean | `false` | 103 |

归一化：`StageSettings.kt:124-125`（`novelAhead` clamp 到 `0..MAX_NOVEL_AHEAD=3`；`novelParallel` clamp 到 `1..MAX_NOVEL_PARALLEL=4`）；常量在 133 / 135 行。

### 5.4 接线点（按模块）

| 文件 | 接线内容 |
|---|---|
| `feature/reader/ReaderViewModel.kt` | `novelStagePresentation`(128) / `novelStageStatus`(139) / `setNovelOverlay()`(947) / `retryNovelStage()`(976) / `refreshNovelArt()`(996)；全文 `novel*` 命中 45 处，是主接线中心 |
| `feature/reader/ReaderScreen.kt` | `novel*` 15 处；`ReaderTypographySheet(...)` 调用在 `ReaderScreen.kt:1529`（**已更新**） |
| `feature/reader/ReaderTypographySheet.kt` | 定义在 `57` 行，新增 9 个参数在 `63-71` 行 |
| `feature/reader/ReaderTypographyBehaviorPages.kt` | 「读小说模式」分区，`novel*` 22 处；分区标题在 `242` 行，`NovelStageStatusCard` 在 `243-247` 行 |
| `feature/reader/ReaderPane.kt` | `novelQuotes` / `novelPlaces`（`novel*` 4 处） |
| `feature/reader/ReaderPaneHolder.kt` | `novel*` 8 处 |
| `feature/reader/ReaderScrollPane.kt` | `novel*` 5 处 |
| `feature/reader/ScrollPaneHolder.kt` | `novel*` 6 处 |
| `feature/reader/ReaderUiState.kt` | `novel*` 2 处 |
| `feature/reader/ReaderTypographyActions.kt` | `novel*` 3 处 |
| `feature/listen/` `StageViewModel` | 舞台状态 |
| `core/library/AudiobookRepository.kt` | `mergeMissingRoles(bookId, candidates)`（`155` 行）——章节整理出的角色名册并入有声书角色名册 |

### 5.5 许可合规状态 ✅ 已完成

- `THIRD_PARTY_NOTICES.md:11` 已声明 CicaTavern（AGPL-3.0）：版本 **2.9.1**，提交 **`f0ccb2dbf47627c79a0a24895911279f7339fef3`**，并说明移植范围（章节整理逻辑 / 整理提示词 / 叠加标记 / 角色名册合并 / 按场景人物补图与 CG 选取流程）。
- `licenses/cicatavern-AGPL-3.0.txt` 已就位。
- **接手后不要删改这两处**，除非同步更新声明内容。

### 5.6 该功能的单元测试（已存在）

`app/src/test/` 下共 **495** 个 Kotlin 测试文件，与新功能直接相关：

| 测试文件 | `Novel` 命中数 |
|---|---|
| `NovelStagePresentationTest.kt` | 20 |
| `NovelStageCompilerTest.kt` | 15 |
| `NovelChapterTextTest.kt` | 15 |
| `NovelStageRepositoryTest.kt` | 11 |
| `NovelMarksCodecTest.kt` | 10 |
| `NovelCastMarksTest.kt` | 5 |
| `NovelStageDaoTest.kt` | 2 |
| `StageSettingsTest.kt` | 16 |
| `AudiobookCastingPersistenceTest.kt` | 6 |

**这些测试现在跑不起来**，因为整个 `:app:compileDebugUnitTestKotlin` 编译失败（见第 6 节）。修好那一处即可全部恢复。

---

## 6. 当前唯一的阻塞点

### 6.1 现象

`:app:assembleDebug` → **BUILD SUCCESSFUL**（主源码没问题）。
`:app:compileDebugUnitTestKotlin` → **FAILED**。

实测输出（本轮复现）：

```
e: .../TabletReaderVisualTest.kt:144:115 Argument type mismatch: actual type is '() -> Unit', but 'StageSettings' was expected.
e: .../TabletReaderVisualTest.kt:144:115 No value passed for parameter 'novelStageStatus'.
e: .../TabletReaderVisualTest.kt:144:115 No value passed for parameter 'novelStageConfig'.
e: .../TabletReaderVisualTest.kt:144:115 No value passed for parameter 'novelMarking'.
e: .../TabletReaderVisualTest.kt:144:115 No value passed for parameter 'novelArt'.
e: .../TabletReaderVisualTest.kt:144:115 No value passed for parameter 'onOpenImageStudio'.
e: .../TabletReaderVisualTest.kt:144:115 No value passed for parameter 'onOpenAiServices'.
e: .../TabletReaderVisualTest.kt:144:115 No value passed for parameter 'onOpenImageGenSettings'.
e: .../TabletReaderVisualTest.kt:144:115 No value passed for parameter 'onOpenTypographyCard'.
```

### 6.2 根因

`ReaderTypographySheet` 在 `ReaderTypographySheet.kt:57-72` 新增了 9 个参数：

```kotlin
stageSettings: StageSettings,
novelStageStatus: com.mozhi.reader.ai.novel.NovelStageStatus?,
novelStageConfig: ReaderViewModel.NovelStageConfigState?,
novelMarking: Boolean,
novelArt: Boolean,
onOpenImageStudio: () -> Unit,
onOpenAiServices: () -> Unit,
onOpenImageGenSettings: () -> Unit,
onOpenTypographyCard: () -> Unit
```

该 composable 全仓库**只有 3 处调用**：

| 位置 | 状态 |
|---|---|
| `feature/reader/ReaderScreen.kt:1529` | ✅ 已更新 |
| `feature/reader/ReaderTypographySheet.kt:57` | 定义处 |
| `app/src/test/.../TabletReaderVisualTest.kt:143-144` | ❌ **未更新 ← 唯一要改的地方** |

### 6.3 修法（很小）

在 `TabletReaderVisualTest.kt:143-144` 的调用点补齐 9 个参数即可，建议传：
`stageSettings = StageSettings()`、`novelStageStatus = null`、`novelStageConfig = null`、`novelMarking = false`、`novelArt = false`，四个 `onOpen*` 传 `{}`。

改完立刻能跑（过滤器名按实际包路径用 `rg` 核对后再用）：

```powershell
.\scripts\gradle.ps1 :app:testDebugUnitTest `
  --tests 'com.mozhi.reader.core.novel.*' `
  --tests 'com.mozhi.reader.ai.novel.*' `
  --tests 'com.mozhi.reader.feature.reader.NovelStageCompilerTest' `
  --tests 'com.mozhi.reader.core.datastore.StageSettingsTest' `
  --tests 'com.mozhi.reader.core.database.NovelStageDaoTest' `
  --tests 'com.mozhi.reader.feature.reader.ReaderViewModelPersistenceTest' `
  --tests 'com.mozhi.reader.feature.listen.AudiobookCastingPersistenceTest' `
  --no-configuration-cache
```

---

## 7. 已知失败 / 不稳定测试（**与本轮无关，不要去修**）

- **7 项稳定失败单测**：
  - 5 项旧的 Room schema 迁移测试
  - 2 项 `ImageStudioVisualTest`
- 这 7 项在状态 B 之前就存在，**不在本次任务范围**。修不修由接手 agent 与用户确认；不要因为它们阻塞而擅自大改数据库迁移逻辑。

---

## 8. 下一步任务清单（按优先级）

### P0 —— 让仓库恢复「全绿」

- [ ] **修 `TabletReaderVisualTest.kt:143-144`**，补齐 `ReaderTypographySheet` 的 9 个新参数（第 6.3 节给了改法）。
- [ ] 重跑 `:app:compileDebugUnitTestKotlin`，确认 BUILD SUCCESSFUL。

### P1 —— 给新功能一个正式身份

- [ ] **定版本号**：建议 `versionCode = 120` / `versionName = "1.24.0"`（改 `app/build.gradle.kts:47-48`）。理由见第 4.2 节。
- [ ] 写 `docs/releases/v1.24.0.md` + `docs/releases/v1.24.0-test-report.md`。
- [ ] `docs/MOREAD_PLAN.md` **追加第 36 节**（当前到第 35 节 / 948 行），描述「读小说模式」。
- [ ] `docs/BUILD_NOTES.md` 补条目。
- [ ] `dist/RELEASE_NOTES.md` / `dist/TEST_REPORT.md` **前插** 1.24.0 段。

### P2 —— 跑测试 + 端到端验证新功能

- [ ] 定向跑第 6.3 节列出的测试套件（新功能相关 + StageSettings + 持久化）。
- [ ] 启动模拟器（AVD `KeyNest_API35`），装 `app-debug.apk`。
- [ ] **覆盖安装验证 39 → 40 迁移**：先用带 1.23.0 的包装一次，再覆盖装新包，确认不崩、数据不丢、两张新表建好。
- [ ] **端到端跑通「读小说模式」**：阅读页 → 底栏「排版」→「更多设置」→「阅读交互」→ 打开小说整理开关 → 走完整理 / 叠加层 / CG 出图。
- [ ] 检查 `app/schemas/.../40.json` 是否已生成。

### P3 —— 出包

- [ ] `:app:assembleDebug` → 复制 APK 到 `dist/mozhi-1.24.0-vc120-debug.apk`。
- [ ] 截图 → `dist/screenshots/`（命名 `xxx-1.24.0.png`）。
- [ ] `Get-FileHash -Algorithm SHA256` → 追加到 `dist/SHA256SUMS.txt`（`HASH` + 两个空格 + `filename`）。
- [ ] 勾选 MOREAD_PLAN 发布项。

---

## 9. 验证边界 —— **以下内容不得写成「已验证」**

交接时最容易出的错：把「没测过」写成「已验证」。以下均为**未验证 / 未实测**：

| 项 | 状态 |
|---|---|
| 云端 TTS（Fish Audio）最终播放成功 | ❌ 未验证（设备网络不通） |
| 单角色「让 AI 帮我选音色」**成功**分配 | ❌ 未验证（设备无可用云端音色；只验证了报错路径） |
| 新插图在正文 / 沉浸演出的端到端 UI | ❌ 未验证（只做了仓储级测试） |
| 帧率 / CPU 量化改善 | ❌ 未测量 |
| 官方 NovelAI 端点、Gemini / Grok / SD-WebUI / ComfyUI | ❌ 未验证 |
| 「读小说模式」全部 UI 路径 | ❌ 未实测（功能刚移植，无文档无版本号） |
| 39 → 40 数据库迁移 | ❌ 未实测 |
| 既有 7 项稳定失败单测 | 已知失败，与本轮无关 |

**写作规范**：只有本文件里明确标注「已核实 / 已实测」的项，才可以写进发布说明和最终回复。

### 9.1 一个历史教训（点读浮条淡出）

之前用短句 TTS 测「浮条淡出到 alpha 0.32」，结果句子 3 秒内就播完了、浮条直接清空，**那张截图证明不了淡出效果**。所以「浮条淡出」这项**不能**写成已验证；要验证得换长句或系统 TTS 慢速模式。

---
## 10. 关键代码索引

### 10.1 点读 / 语音

| 位置 | 内容 |
|---|---|
| `core/datastore/StageSettings.kt` | 读小说模式 6 个新开关（93-103 行） |
| `feature/reader/ReaderPane.kt:490-513` | 点句命中判定 + 左右边缘翻页 |
| `feature/reader/ReaderTapDirection.kt:34` | `SENTENCE_TAP_EDGE = 0.12f`（边缘翻页触发宽度） |
| `feature/reader/ReaderTransientOverlays.kt:48` | 点句朗读浮条（换音色 / 停止） |
| `core/speech/TapSentenceVoiceResolver.kt:24` | 音色解析 + 旁白归一化 |
| `core/library/AudiobookRepository.kt:203` | `rememberTapVoice(...)`（记住本书音色选择） |
| `feature/listen/AudiobookRoleScreen.kt:456` | 「让 AI 帮我选音色」入口 |
| `feature/listen/AudiobookRoleViewModel.kt:146` | `assignVoice(...)` |
| `core/library/AudiobookRepository.kt:155` | `mergeMissingRoles(...)`（小说名册并入有声书名册） |

### 10.2 选区工具栏

| 位置 | 内容 |
|---|---|
| `feature/reader/SelectionToolbarItems.kt` | 工具栏项 id 与 `split`（首排/次排）定义 |
| `feature/reader/ReaderTypographyBehaviorPages.kt:74-96` | 工具栏配置 UI |

### 10.3 插图 / 生图

| 位置 | 内容 |
|---|---|
| `core/library/IllustrationRepository.kt:52-57, 85` | 有可靠锚点的新插图自动排入正文；`setArtEmbedded(bookId, true)` |
| `app/src/test/.../core/library/IllustrationRepositoryTest.kt` | 验证「真正调用 setArtEmbedded」且纯书籍图不触发 |

### 10.4 「读小说模式」（状态 B）

| 位置 | 内容 |
|---|---|
| `ai/novel/NovelStageRepository.kt` | 主类：整理调度 / 补图 / CG 选取 |
| `ai/novel/NovelMarkDirector.kt` | 导演：调 AI 做章节整理 |
| `core/novel/NovelStagePresentation.kt` | 舞台呈现投影 |
| `core/novel/NovelChapterText.kt` | 章节 → 段落 |
| `core/novel/NovelMarksCodec.kt` / `NovelMarksJson.kt` | 标记编解码 |
| `core/novel/NovelCastMarks.kt` | 角色名册规范化 |
| `core/database/MoReadDatabase.kt:117` | `VERSION = 40` |
| `core/database/DatabaseMigrations.kt:11` | `Migration39To40` |
| `core/database/entity/NovelStageEntities.kt:12, 36` | 两张新表 |
| `feature/reader/ReaderViewModel.kt:128,139,947,976,996` | 状态暴露与三个动作 |
| `feature/reader/ReaderTypographyBehaviorPages.kt:242` | 「读小说模式」分区 UI |
| `feature/reader/ReaderTypographySheet.kt:57-72` | 9 个新参数（阻塞点源头） |

### 10.5 文档索引

| 文件 | 说明 |
|---|---|
| `docs/MOREAD_PLAN.md` | 主计划（948 行，最新第 35 节 / 1.23.0） |
| `docs/BUILD_NOTES.md` | 构建环境、安装、截图、单测命令 |
| `docs/CODE_MAP.md` | 代码地图 |
| `docs/TABLET_UI.md` | 平板 UI |
| `docs/LOCALIZATION.md` | 本地化 |
| `docs/READER_STYLE_CSS.md` | 阅读样式 |
| `docs/RETRIEVAL_EVALUATION.md` | 检索评测 |
| `README.md` / `README.zh-CN.md` | 双语 README |
| `THIRD_PARTY_NOTICES.md` | 第三方许可（**第 11 行是 CicaTavern 声明**） |

---

## 11. 安全、许可与签名约束

### 11.1 API Key —— 只能用占位符

用户提供的两个 key **只以占位符形式出现在对话里**，代码/配置/文档里一律用占位符：

| 服务 | Base URL | 模型 | 占位符 |
|---|---|---|---|
| Fish Audio（TTS） | `https://api.fish.audio/v1` | `s3-pro-free` | `[REDACTED: use locally configured credential]` |
| 生图中转 | `https://api.cunzaijiang.cn` | `nai-diffusion-4-5-full` | `[REDACTED: use locally configured credential]` |

**绝对禁止**：打印明文 key、把明文 key 写进源码/文档/`local.properties`、把明文 key 写进任何输出。用户发来 key 时，回应里也不复述明文。

### 11.2 许可

- 本项目自身：`LICENSE`（35,139 字节）。
- 移植代码：**AGPL-3.0**（CicaTavern）→ 必须保留 `THIRD_PARTY_NOTICES.md` 的声明和 `licenses/cicatavern-AGPL-3.0.txt`。
- 新增任何第三方素材/代码时，同步更新 `THIRD_PARTY_NOTICES.md`。

### 11.3 签名

见第 4.1 节：**当前只能出 debug 签名包**，必须在所有对外产物说明中写明。

### 11.4 版本控制

⚠️ **仓库没有 `.git`**（已核实 `Test-Path .git` = **False**）。

→ **不要 `git commit`、不要建分支、不要指望 `git diff`**。改动直接落在文件系统上。

（注：外层 `D:\1_ze zhuan yong\日用软件开发` 目录看起来像一个含 `app/`、`dist/` 的 Gradle 工程，但**真正的项目在 `MoRead/` 子目录**，务必不要在错误目录操作。）

---

## 12. 与用户 / 环境协作的约定

- **PowerShell 必须显式指定**：`shell=powershell`。不指定会误入 WSL，路径全部失效。
- **`rg` 多模式要用多个 `-e`**：单次 `-e` 里写 `a|b` 会被 shell 误解析成管道。
- **没有 `head`**：用 `Select-Object -First N`。
- **`update_plan` 工具不可用**。
- **不要主动开子代理**。
- **不要修无关的既有告警**（例如那 7 项稳定失败单测）。
- **PowerShell 写文件到中文路径**：`dist/` 这类含中文的路径，直接写可能出问题；先写/拉到 `C:\tmp\moread_shots\` 再复制。
- **不做破坏性删除**；删改前先确认绝对路径在目标目录内。

### 12.1 用户的沟通偏好

- 偏好**直接做完交付**，不喜欢反复确认；能自己判断的就自己判断。
- 经常会在深夜测试后给一句话反馈（如「我测试了，应该行了」「不用了，直接交付」）。
- 最终回复用**中文**，结论先行，不要长篇复述过程。
- 用户会自己实测功能，所以**必须区分「我测了」和「我推测」**，他会据此判断。

---

## 13. 交接检查清单（接手 agent 自检）

开工前请逐条确认：

- [x] `dist/mozhi-1.24.0-vc120-debug.apk` 已包含三模式架构、ST-DrawAssistant 修复、跨章立绘去重与换装确认、正文插图默认嵌入及 UI 重组。
- [x] 17 套定向单元测试（80 项）已在 `M:` 映射环境下全部通过，`:app:assembleDebug` 成功并在 `6e2aaa98` 安装启动成功。
- [ ] 当前仓库**无 `.git`**；如需回溯修改请谨慎直接改动源码，且尽量保持 Room `VERSION = 40` 不破坏用户数据。
- [ ] 待用户在真机 `6e2aaa98` 上完成三模式 UI 与实测生图反馈后，视需要补充 `docs/releases/v1.24.0.md` 与 `dist/SHA256SUMS.txt`。
- [ ] 产物**只能 debug 签名**，不能冒充正式 release。
- [ ] **F 阶段已排除**，不要去实现「听书页制作有声书入口」等。
- [ ] API Key **绝不打印或落盘明文**。
- [ ] 构建与单测**必须通过 `M:` `subst` 盘符或 `scripts/gradle.ps1`**（中文路径下 `@argfile` 会导致测试进程 `ClassNotFoundException`）。
- [ ] `THIRD_PARTY_NOTICES.md:11` 的 AGPL 声明不能删。

---

## 附：一句话状态总结

> **1.24.0-vc120 三模式拆分、生图独立开关、跨章立绘去重+换装用户确认、正文插图默认嵌入与 UI 重组已全部实现，17 套核心单测（80 项）全部通过，Debug APK 已构建并安装到真机 `6e2aaa98`；当前最需要的是真机实测 UI 与实际生图链路，以及视需要补齐 1.24.0 发布记录。**
