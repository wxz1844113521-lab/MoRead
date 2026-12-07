> 归档说明（2026-12-07）：此计划以 1.24.1 / Room 40 为基线，后续功能已在 1.28.0 完成或被新计划取代。仅供历史追溯，不作为当前开发任务；现状以 [最新交接](../AGENT_HANDOFF.md)、[代码地图](../CODE_MAP.md) 和 [发布记录](../releases/v1.28.0.md) 为准。本文中的旧命令、行号、绝对路径与任务状态均未经更新。

# MoRead 下一阶段迭代可执行计划（Codex / GPT 接手版）

> 基准基线：`1.24.1-vc121`（含 2026-12-06 晚间完成的全局「绘画助手工坊」、AI 与伴读精简、书籍插图四页签瘦身、「语音朗读」卡片化美化）
> 目标执行者：Codex / GPT 编码代理
> 仓库约束：
> - 仓库根目录 `D:\1_ze zhuan yong\日用软件开发\MoRead`（含中文，**禁止直接在该路径执行 Gradle**；必须用 `subst M: "D:\1_ze zhuan yong\日用软件开发\MoRead"` 在 `M:\` 下跑 `.\gradlew.bat ... -PmoreadTestForks=1 --no-configuration-cache`）。
> - 环境变量：`JAVA_HOME=C:\Users\ze233\.gradle\jdks\jetbrains_s_r_o_-21-amd64-windows.2`、`ANDROID_HOME=D:\Android\Sdk`、`GRADLE_USER_HOME=C:\gradle-home`。
> - 严禁新增硬编码中文界面文案到 `feature/`、`ui/`、`MainActivity.kt`：全部写入 `app/src/main/res/values/*.xml` 与 `values-en/*.xml`（受 `HardcodedTextRatchetTest` 约束）。
> - Room 当前版本 `VERSION = 40`，非必要勿改表结构；若改表必须补齐 `Migration` 与 `Schema` 测试。

---

## 阶段总览（建议按 P0 → P1 → P2 顺序交付）

| 优先级 | 模块 | 核心目标 | 主要涉及文件 |
|---|---|---|---|
| **P0-1** | 视觉小说人物立绘 | 借鉴 CicaTavern `cutout.js` 实现人物立绘自动去白边/抠图与历史立绘兼容补抠 | `core/media/PortraitCutout.kt`（新）、`NovelStageRepository.kt`、`NovelVnScreen.kt` |
| **P0-2** | 生图进度与纠错 | 细粒度阶段进度条 + 多图/失败单张独立补救重抽 + NovelAI 免费档硬拦截保护 | `ImageGenerationPanel.kt`、`IllustrationQueuePage.kt`、`ImageStudioViewModel.kt`、`ImageApiSettingsStore.kt`、`ImageGenSettingsScreen.kt` |
| **P1-1** | 工坊 ↔ 阅读器闭环 | 生图面板一键插入工坊素材、顶部秒切生图方案预设、`ImageGenSettingsContent` 卡片化视觉对齐 | `ImageGenerationPanel.kt`、`ImageGenSettingsScreen.kt`、`StudioAssetsPage.kt` |
| **P1-2** | 语音朗读体验补充 | AI TTS 连通性校验反馈、自定义试听片段 | `TtsSettingsScreen.kt`、`TtsSettingsViewModel.kt` |
| **P2** | 工程测试全绿收口 | 修复 `ImageStudioVisualTest` 2 条陈旧断言，迁移硬编码中文恢复 `HardcodedTextRatchetTest` 全绿 | `ImageStudioVisualTest.kt`、`HardcodedTextRatchetTest.kt`、`hardcoded-han-baseline.txt` |

---

## P0-1：视觉小说人物立绘自动抠图 / 去白边（借鉴 CicaTavern）

### 1. 问题现状
- MoRead 视觉小说模式通过 [NovelStageRepository.kt](file:///D:/1_ze%20zhuan%20yong/日用软件开发/MoRead/app/src/main/java/com/mozhi/reader/ai/novel/NovelStageRepository.kt) 的 `drawSprite`（L1340-1367，`ASSET_SPRITE`）与换装分支（L983-1010，`ASSET_SPRITE_OUTFIT`）生成角色立绘并落盘，随后在 [NovelVnScreen.kt](file:///D:/1_ze%20zhuan%20yong/日用软件开发/MoRead/app/src/main/java/com/mozhi/reader/feature/reader/novelvn/NovelVnScreen.kt#L227-L242) 以 `AsyncImage(File(path))` 直接叠在背景上方。
- 生图模型返回的是不透明白底/纯色底位图，叠加在场景背景图上会出现整块白边/矩形背景框。

### 2. 可借鉴的成熟实现（已核实路径）
- 参考实现：[cutout.js](file:///D:/1_ze%20zhuan%20yong/日用软件开发/_research/CicaTavern/web/shared/cutout.js) 与单元测试 [cutout.test.mjs](file:///D:/1_ze%20zhuan%20yong/日用软件开发/_research/CicaTavern/test/cutout.test.mjs)。
- 核心算法流程（共 7 步，纯像素运算无需外部推理模型）：
  1. **已透明跳过**：检测顶行像素若 >50% Alpha < 16，认为已抠图直接返回 `ok = true`。
  2. **`clearBars` 对称黑/白边清理**：检测上下或左右对称出现 ≥3 像素的纯色窄带（色差容差 6/12），预先标为可清除边条。
  3. **`edgeColour` 采样背景主色**：只采样顶行与上半部分左右边缘（`height * 0.55`，避免下半身宽松裙摆/服饰干扰），量化至 4-bit 桶统计众数；若存在白色候选（`min(r,g,b) >= 224`）且边缘占比 `>= 0.3`，优先将其作为背景色；主背景占比 `< 0.4` 时判为复杂场景 `'busy'` 直接放弃抠图。
  4. **`edgeRegions` 边缘泛洪与轮廓保护**：从四边及对称边条像素做 4-邻域泛洪，颜色容差 `tolerance = 28`；被人物割断的封闭小背景块（如臂弯/双腿间）仅当边界在 `OUTLINE_REACH = 8` 像素内撞到深色描边（`distance > OUTLINE(90)`）或暖色皮肤（`SKIN_CONTRAST = 45`、`SKIN_WARMTH = 20`）且满足描边占比 `>= OUTLINED(0.6)` 时才清除，防止误扣延伸到边缘的白丝袜或白发。
  5. **边缘半透明抗锯齿柔化**：紧邻已清除像素的前景边界按与背景色距离平滑衰减 Alpha（下限 `0.25`），消除锯齿白边。
  6. **`dropStrays` 去飞溅杂点**：对保留像素做 8-邻域连通域扫描，仅保留最大主体以及面积达到主体 `>= 6%`（未触边）或 `>= 50%`（触边）的大部件（如分离武器），清理背景飘浮噪点。
  7. **自检与保守回退**：若去除比例 `<= 8%`（`'fill'`）、`>= 92%`（`'faint'`）或上半两侧边缘残留过多不透明像素 `> 30%`（`'edge'`），判定抠图异常，**安全回退保留原图**。

### 3. 具体开发任务
1. **新建纯 Kotlin 像素抠图模块** `app/src/main/java/com/mozhi/reader/core/media/PortraitCutout.kt`：
   - 对照 `cutout.js` 实现 `PortraitCutout.removePlainBackground(bitmap: Bitmap, tolerance: Int = 28): CutoutResult`，直接操作 `IntArray` ARGB 像素缓冲区（`Bitmap.getPixels` / `setPixels`，确保输出 `Bitmap.Config.ARGB_8888` 与 `hasAlpha = true`）。
   - 注意性能：先对过大的输出（如有必要）按原尺寸运行，估算 1024px 级图单帧单次约 10–30ms；务必确保落盘格式强走 **PNG**（含 Alpha 通道，不能走 WebP 有损/JPEG 铺白底覆盖，哪怕全局存储设置选了 JPEG！）。
2. **接入立绘生图落盘链**：
   - 追踪 `NovelStageRepository.generateArtTracked` 内部调用的保存路径（如 `ImageConsistencyRepository` / `AiMediaGenerationService` / `IllustrationRepository`），为立绘调用增加标志位（如 `cutoutPlainBackground: Boolean = false`）或在 `drawSprite` / `ASSET_SPRITE_OUTFIT` 保存后立即可靠重写该文件为透明 PNG（并同步更新 `ImageStorageSettings` 元数据写出逻辑，避免写入参数时转回 JPEG）。
3. **兼容已生成的旧立绘缓存**：
   - 在 `NovelStageRepository.observeVnChapterData` 或 `NovelVnViewModel` 展示时，或提供后台异步小工具函数（通过同目录标记文件 `.cutout-done` 或检测 PNG 四角/顶行不透明状态），在后台线程池 (`Dispatchers.Default`) 对尚未去白边的历史立绘跑一次幂等抠图并刷新展示。
4. **单元测试** `app/src/test/java/com/mozhi/reader/core/media/PortraitCutoutTest.kt`：
   - 从 `CicaTavern/test/cutout.test.mjs` 移植核心用例：白底+白色内衬/白丝人物不误删内部、手臂间封闭白隙可清、杂点清除、复杂场景图自动 `ok = false` 保守回退。

---

## P0-2：生图进度掌控感 + 失败单张补救 + 免费档硬锁

### 1. 生图面板细粒度进度与单张重试
- **改动文件**：`ImageGenerationPanel.kt`、`ImageStudioViewModel.kt`
- **具体要点**：
  - 把 `ImageGenerationPanel` 顶部的 `Box(height = 20.dp)` 升级为卡片内阶段指示区：显示当前处于「① 编排提示词 / ② 请求生图模型（第 X/N 张）/ ③ 写入图库」，附 `LinearProgressIndicator(progress = ...)`。
  - 当 `count > 1` 并发/顺序生成多张时，在 `StudioState` 中为每个槽位保留轻量状态列表（`SlotStatus`: Pending / Running / Succeeded(entity) / Failed(errorMessage)），不再全成功才更新或仅显示单条总体错误；失败槽位直接在候选网格占位显示错误摘要与 **「重试此张」** 按钮，只补抽缺失的那一张。
- **批量队列页增强**（`IllustrationQueuePage.kt`、`ImageStudioViewModel.kt`）：
  - 在 `queue` 顶部增加整体 `LinearProgressIndicator` 与按状态统计胶囊（已完成 / 失败 / 等待中）。
  - 存在失败项且队列未运行时，顶部直接给出 **「重试全部失败项」** 按钮（不覆盖已成功章节）。

### 2. NovelAI 等付费档安全锁（防超额扣费）
- **改动文件**：`ImageApiSettingsStore.kt`、`ImageGenSettingsViewModel.kt`、`ImageGenSettingsScreen.kt`、`AiMediaGenerationService.kt`（核对实际调用入口）
- **具体要点**：
  - 在 `ImageApiSettings` 增加 `val freeTierOnlyGuard: Boolean = false`（通过 DataStore JSON 扩展，不涉及 Room 升级）。
  - 在 `ImageGenSettingsContent` 增加开关 **「免费档保护锁（命中点数扣费档时拦截提示）」**（对 NovelAI 展示）。
  - 在发起生图前校对 `estimatedBillingTier(requestedSize)` 与参考图计数：若开启保护且即将触发 `PAID_ANLAS`：
    - 后台自动任务（剧场、视觉小说补图、随读段评配图）自动降级为 `FREE_TIER` 安全分辨率 `832x1216`（或跳过并回报提示）；
    - 手动在工作台点生成时弹窗提醒预估扣费点数/原因，确认后放行或一键切换为免费档尺寸。

---

## P1-1：全局工坊 ↔ 生图面板打通 &「接口与存储」卡片化对齐

1. **生图面板直插工坊素材**
   - 在 [ImageGenerationPanel.kt](file:///D:/1_ze%20zhuan%20yong/日用软件开发/MoRead/app/src/main/java/com/mozhi/reader/feature/illustration/ImageGenerationPanel.kt#L153-L168) 的高级区及出场角色区旁增加 **「+ 工坊素材」** 按钮，点击弹出 `ModalBottomSheet` 展示 `state.materials`（支持按收藏/人物/场景/服饰筛选），点击任意素材**就地追加**其展开后的正负词与参考图到当前草稿（不关闭生成面板），并 `touchMaterial(id)` 记录使用次数。
2. **顶部快速切换 API 预设**
   - 在 `ImageGenerationPanel`（L77-L82 `当前生图：${state.backend}` 行）点击除可进设置外，若用户有多套已命名 `ImageApiPreset`，提供快捷切换弹窗直接切换当前 `activePresetId`，免去多层跳转。
3. **`ImageGenSettingsContent` 卡片化对齐**
   - 把 [ImageGenSettingsScreen.kt](file:///D:/1_ze%20zhuan%20yong/日用软件开发/MoRead/app/src/main/java/com/mozhi/reader/feature/settings/ImageGenSettingsScreen.kt#L236-L745) 内部的扁平 `Surface` 块全部重构为 `MoReadSection` + `MoReadBlock` + `MoReadRowDivider`（统一圆角框与语义抬头图标）。
   - **强制红线**：务必保留 `testTag("image-settings-form")`、`testTag("image-settings-save-bar")`、外层单次 `imePadding()` 以及 `"Base URL"` / `"当前方案 API Key"` / `"模型"` 输入框标签，确保 [ImageGenSettingsImeTest.kt](file:///D:/1_ze%20zhuan%20yong/日用软件开发/MoRead/app/src/test/java/com/mozhi/reader/feature/settings/ImageGenSettingsImeTest.kt) 原样 100% 通过。

---

## P1-2：TTS 语音设置与试听闭环补充

- 在 [TtsSettingsScreen.kt](file:///D:/1_ze%20zhuan%20yong/日用软件开发/MoRead/app/src/main/java/com/mozhi/reader/feature/settings/TtsSettingsScreen.kt) 与 `TtsSettingsViewModel.kt` 中：
  - 为 AI TTS 连接卡补齐轻量状态结果徽标（上次试听/连接成功时间与错误详情展开，方便定位 `401 / 404 / voice_id` 填错）。
  - 增加自定义试听例句输入弹框（默认使用内置例句，用户可填入带情绪/旁白的试听句子）。

---

## P2：工程质量与测试基线全绿收口

1. **修复 [ImageStudioVisualTest.kt](file:///D:/1_ze%20zhuan%20yong/日用软件开发/MoRead/app/src/test/java/com/mozhi/reader/feature/illustration/ImageStudioVisualTest.kt) 中 2 条既有失败断言**：
   - `workbenchOpensDetailsBeforeRedrawingAndClosesBackToGallery`（L314-315）：现网行为已改为点击 `workbench-tile-21` 先开灯箱 `openLightbox`，灯箱内点「详情」才开 `openDetail`。同步补全 `openLightbox` 交互链断言或为卡片菜单增加「详情」动作。
   - `materialsOwnTheLibraryHubsAndLexiconDoesNotDuplicateThem`（L194-199）：`lexiconPage` 当前仅在 `showCustomButton = true` 时带 `lexicon-open-custom`，确认产品意图后决定在单书 `StudioPage.LEXICON` 是否保留该按钮并更新对应测试。
2. **清理 i18n 棘轮基线（[HardcodedTextRatchetTest.kt](file:///D:/1_ze%20zhuan%20yong/日用软件开发/MoRead/app/src/test/java/com/mozhi/reader/core/i18n/HardcodedTextRatchetTest.kt)）**：
   - 将 `NovelStageArtBoard.kt`、`NovelVnScreen.kt`、`NovelVnViewModel.kt`、`ImageGenSettingsScreen.kt`、`ReaderTypographyBehaviorPages.kt` 等增量硬编码中文迁入 `res/values/strings.xml` + `values-en/strings.xml`，之后执行：
     `MOREAD_UPDATE_I18N_BASELINE=1` 刷新 `src/test/resources/i18n/hardcoded-han-baseline.txt`（仅针对非界面诊断文本），直至 `:app:testDebugUnitTest` 整套回归 0 失败。

---

## 每阶段验收检查清单（Codex 执行完毕必跑）

1. **编译 & 单元/UI 全回归（在 `M:\` 盘符下运行）**：
   ```powershell
   $env:JAVA_HOME='C:\Users\ze233\.gradle\jdks\jetbrains_s_r_o_-21-amd64-windows.2'
   $env:ANDROID_HOME='D:\Android\Sdk'
   $env:GRADLE_USER_HOME='C:\gradle-home'
   subst M: 'D:\1_ze zhuan yong\日用软件开发\MoRead'
   Push-Location 'M:\'
   .\gradlew.bat :app:testDebugUnitTest :app:assembleDebug -PmoreadTestForks=1 --no-configuration-cache
   Pop-Location
   subst M: /D
   ```
2. **真机安装与启动核验**：
   - 复制 `app\build\outputs\apk\debug\app-debug.apk` 到 `dist\`，计算精确大小与 SHA-256。
   - 使用 `D:\Android\Sdk\platform-tools\adb.exe -s 6e2aaa98 install -r <apk>` 安装，确认冷启动 `pidof com.mozhi.reader` 与 `logcat AndroidRuntime:E` 无异常。
   - **重要实测检查**：在视觉小说模式打开一章生成/已有立绘，确认透明抠图生效、人物四周无白边、背景场景完整透出。

