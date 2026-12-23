# MoRead 接手计划清单

日期：2026-12-04
基线：`ovo066/MoRead` @ `c95ee3d`（1.6.0，versionCode 90，Room v35，GPL-3.0）
参考：`CicaTavern`（AGPL-3.0）、`st-api-vault`、`ST-DrawAssistant`、`ST-iPhonie`

## 1. 已确认的产品方向

- 以**小说阅读**为中心，AI 是阅读增强，不把产品变成聊天酒馆。
- 接受适度重构，只要最终体验更好。
- 技术路线：**扩充 MoRead**，不精简 CicaTavern。原因：
  - MoRead 已是原生 Kotlin/Compose，阅读、排版、TTS、有声书、角色卡、记忆都在同一进程内。
  - CicaTavern 是 Node + WebView 外壳，阅读能力要靠 Web 排版，端上成本与体验都更差。
  - 本机现有 Android SDK、模拟器和 1.6.0 基线可直接迭代。

## 2. 现状盘点（1.6.0 已有）

| 能力 | 现状 | 差距 |
| --- | --- | --- |
| 阅读 | 自绘排版、翻页/滚动、批注、书签、搜索、繁简 | 基本够用 |
| 有声书 | 角色提取 → 剧本 → 配音 → 播放，音色按书保存（`audiobook_roles.voiceId`） | 入口藏在书籍详情二级页；阅读页没有“点句即读” |
| 听书 | 系统 TTS + 云端 TTS，逐句、跨章、通知栏 | 与“有声书音色”是两套设置 |
| 角色卡 | SillyTavern PNG/JSON 导入、世界书 | 无角色↔音色的一处总览 |
| AI 伴读 | Agent、检索、记忆、段评、插图 | 阅读页入口多，新手找不到 |

## 3. 本轮改造目标（P0）

1. **点句朗读**：阅读页点击正文句子 → 直接朗读；长按仍走选区工具条。
2. **音色入口**：朗读时可见的音色切换入口，不打断阅读。
3. **人物音色记忆**：同一人物自动复用上次音色；同一本书下次制作有声书仍生效。
4. **一处管理**：书籍详情提供“人物与音色”总览页，角色、音色、试听、批量改引擎集中。
5. **入口收敛**：有声书制作不再只藏在“更多”，在听书/详情页给出明确主入口。

## 4. 工作清单

### 阶段 A：基线可构建
- [x] A0 环境已核对：JDK 21 位于 `C:\Users\ze233\.gradle\jdks\jetbrains_s_r_o_-21-amd64-windows.2`；SDK 已补装 `platforms;android-37.0` 与 `build-tools;37.0.0`
- [x] A1 用 JDK 21 + SDK 37 跑通 `assembleDebug`（用 `scripts/gradle.ps1` 规避中文路径）
- [x] A2 安装到 `emulator-5554`，1.6.0 基线可启动
- [x] A3 记录构建命令、耗时与已知告警到 `docs/BUILD_NOTES.md`

### 阶段 B：数据与领域模型
- [x] B1 审计现有持久化：`audiobook_roles` 已按 `bookId` 保存 `engine + voiceId`，P0 直接复用，未加表/加列
- [x] B2 明确音色 id 的稳定键：云端用 `providerHint + voiceId`，系统用 `system-voice:` 编码
- [x] B3 角色改名/别名合并时保留音色，不因重新选角清空
- [x] B4 现有字段够用，本轮不改 schema，仍为 Room v35

### 阶段 C：点句朗读
- [x] C1 在阅读页把“单击正文”解析为句子范围（复用 `hitTextPos` + `SentenceSegmenter` + 对白规则）
- [x] C2 点击后调用现有 `ReaderSelectionMediaViewModel.speak`，不新建 TTS 通道
- [x] C3 点击朗读时按“当前句说话人”选音色：有有声书角色则用角色音色，否则用听书默认音色
- [x] C4 朗读浮条：换音色/停止，3 秒无操作淡到 0.32 透明度，点一下恢复
- [x] C5 与翻页、选区、菜单点击的冲突处理：只在正文命中区触发，左右 12% 边缘仍翻页，双栏 spread 不触发

### 阶段 D：人物音色记忆
- [x] D1 浮条常驻「换音色」，随时可改，不打断朗读
- [x] D2 选择后写回该书角色（无角色则新建），下一次同人物直接复用
- [ ] D3 同一角色卡跨书导入时，提供“沿用上次音色”选项
- [ ] D4 设置页展示“本书已绑定音色的人物”与解绑入口

### 阶段 E：人物与音色总览页
- [x] E1 书籍详情新增入口“人物与音色”
- [x] E2 列表：旁白与角色分组、音色、试听、别名、编辑
- [ ] E3 批量操作：全部旁白用某音色、全部角色用某引擎、清空未使用绑定
- [ ] E4 从总览直接跳到有声书制作，并带上当前选角
- [ ] E5 空状态引导：先提取人物，再配音色

### 阶段 F：有声书入口与流程（本轮不做，已确认排除）
- [ ] F1 听书页顶部增加“制作有声书”主按钮
- [ ] F2 制作页显示“已绑定音色 x/y”，未绑定人物可一键用 AI 选角
- [ ] F3 制作完成后，阅读页点句优先播放已合成音频，没有再走实时 TTS
- [ ] F4 断点续做：关闭页面后回来保留章节与选角进度

### 阶段 G：质量与回归
- [ ] G1 单元测试：句界切分、音色键稳定性、角色合并保留音色
- [ ] G2 Room 迁移测试：v35 库升级后角色音色不丢
- [ ] G3 模拟器手测脚本：导入样书 → 点句朗读 → 换音色 → 重启 → 仍生效
- [ ] G4 性能：点句到出声的首字延迟，系统 TTS < 300ms，云端有明确 loading
- [ ] G5 无网络/无 Key 时降级：只用系统 TTS，不报错、不空转

### 阶段 H：交付
- [x] H1 版本号 1.7.0 / versionCode 91
- [x] H2 更新 `README.zh-CN.md`、`README.md` 与 `docs/releases/v1.7.0.md`
- [x] H3 产出 debug APK 与截图，放到 `dist/`
- [x] H4 保留 GPL-3.0 与第三方声明（未改动）

## 5. 明确不做

- 不做在线书源、不做账号体系、不做云同步（WebDAV 已有，保持可选）。
- 不把 CicaTavern 的视觉小说/掷骰/战斗整包搬进来；只借鉴“角色音色稳定”和“点句交互”。
- 不复制 CicaTavern 代码（AGPL），只参考交互与数据概念，MoRead 侧独立实现。
- 不在本轮重写阅读排版引擎。

## 6. 风险

| 风险 | 影响 | 对策 |
| --- | --- | --- |
| 单击已被翻页占用 | 点句朗读与翻页冲突 | 只在文本命中区触发；空白区仍翻页；提供开关 |
| 说话人识别不准 | 点句用错音色 | 置信度低时用旁白音色，并在浮条显示当前人物，可一键改 |
| 云端 TTS 首字慢 | 点击后无反馈 | 先播“正在合成”，超过 800ms 给可取消提示 |
| 角色重提取覆盖音色 | 用户配置丢失 | 合并键用姓名+别名，保留 `voiceId`，仅新增角色才赋默认 |
| SDK 37 / AGP 9 构建环境 | 首次构建失败 | 阶段 A 先解决，必要时临时降 compileSdk 到 36 验证功能 |

## 7. 验收标准

1. 阅读页单击任意一句正文，2 秒内开始朗读（系统 TTS）或有明确的合成进度。
2. 同一人物第二次出现时，自动使用第一次选定的音色，无需再选。
3. 退出 App、重启手机后，同一本书的人物音色仍然保留。
4. 书籍详情能一屏看到所有人物及其音色，并能试听。
5. 从听书页两次点击内可以进入“制作有声书”。
6. 无 API Key 时，以上流程仍可用系统 TTS 完成。

## 8. 增量迭代：生图工作台（1.8.0）

日期：2026-12-04  
参考：`ST-DrawAssistant`（GPL-3.0，仅研究产品结构与交互，不复制代码）  
版本：`1.8.0` / versionCode `92`；Room schema 不变。

### 已实现

- [x] 生图工作室首页升级为五页签工作台：作品、提示词、画风、人物、队列。
- [x] 作品页支持搜索提示词/原文/人物/服务，按章节和服务筛选，按最新/最早/章节排序。
- [x] 作品页支持收藏筛选、双列网格、批量选择、全选当前结果、清空选择和批量删除。
- [x] 批量导出作品元数据 JSON，包含原文定位、提示词、人物、配方和文件路径，不重复复制图片。
- [x] 作品详情展示原图、原文、正/负提示词、人物、章节、字符位置、服务、画风、尺寸、种子、参考图、生成时间和文件信息。
- [x] 详情支持收藏、导出图片、复制原文/提示词/元数据、调整后重绘和删除。
- [x] 支持清理未收藏或全部插图；队列运行中禁止清理，避免与生成任务竞争；删除统一走现有 `IllustrationRepository`。
- [x] 提示词库、画风模板、人物资料和生成队列继续复用原有页面与业务逻辑，没有建立第二套数据。
- [x] 新增纯逻辑测试与 Compose 视觉测试，覆盖筛选、排序、批量选择、导出结构、详情、清理确认及中英文布局。

### 验证边界

- [x] 工作台 Repository、筛选/导出逻辑、Compose 交互、全量单元测试和 Debug 构建已验证。
- [ ] 真实付费生图调用：当前环境没有用户 API Key，未发起付费请求，也未伪造结果。
- [x] 本轮未修改数据库结构，不涉及 Room 迁移；旧插图、提示词、人物形象、画风和队列数据保持兼容。
- [x] `ST-DrawAssistant` 采用 GPL-3.0；本轮只借鉴工作台信息架构和交互，不包含其代码复制。

## 9. 增量迭代：沉浸对白朗读键（1.8.1）

日期：2026-12-04  
参考：`ST-iPhonie` 酒馆插件的小波纹朗读按钮（只借鉴交互观感，不复制代码）  
版本：`1.8.1` / versionCode `93`；Room schema 不变。

### 已实现

- [x] 全屏演出模式中，只有对白气泡显示朗读键；旁白、心声、系统提示不显示。
- [x] 朗读键是五根细声波，不画厚底；正在朗读时变朱砂色并错峰起伏，带极淡呼吸环。
- [x] 点一句读这一句；同句再点停止，换句先停上一句。
- [x] 有朗读键时隐藏气泡侧面的朱砂装饰竖线，正文右侧预留空间，不压字。
- [x] 只有正在朗读的按钮才启动无限动画，静止气泡不后台空转。
- [x] 设置入口为舞台「更多 › 声景 › 对白朗读键」，默认开启，可关闭后恢复原气泡装饰。
- [x] 复用阅读页点句朗读的说话人解析、音色选择、合成缓存与播放链路。

### 验证边界

- [x] `StageCompilerTest` 17 项通过；Debug 构建与模拟器安装通过。
- [x] 模拟器实机确认：对白有波纹、旁白没有；点击不误翻拍；关闭开关后波纹消失，重新开启恢复。
- [ ] 当前模拟器没有可用的系统 TTS，远程 Fish TTS 返回网络错误，真实发声、朗读激活态与停止播放尚未实测。

## 10. 修复：点句朗读卡在「正在合成语音」（1.8.2）

日期：2026-12-04  
版本：`1.8.2` / versionCode `94`；Room schema 不变。

### 根因

`stopAudio()` 在清空朗读队列时把连续朗读的暂停标志 `queuePaused` 置为 `true`。
单句朗读（阅读页点句、舞台对白波纹键）先调用 `stopAudio()`，随后复用同一个
`playAndWait()` 播放通道；后者看到「已暂停」就直接返回，导致合成完成后既不播放
也不收尾，状态一直停在「正在合成语音…」。

### 修复

- [x] 结束朗读时同步复位 `queuePaused`，暂停状态只由 `pauseReading()` 设置。
- [x] `playAndWait()` 返回播放结果；准备失败时清除进度并提示「音频无法播放」，不再静默卡住。
- [x] 新增 `ReaderSelectionMediaPauseStateTest` 回归测试，锁定「停止后不得残留暂停标志」。

### 验证边界

- [x] `ReaderSelectionMediaPauseStateTest` 通过；`:app:compileDebugKotlin` 与 `assembleDebug` 通过；1.8.2 已安装到模拟器。
- [ ] 真实云端发声仍取决于用户的网络与 Fish 密钥；本次修复只针对「合成完成后不播放」。

## 11. 增量迭代：沉浸演出目录与舞台生图（1.9.0）

日期：2026-12-05  
版本：`1.9.0` / versionCode `95`；Room schema 不变。

### 已实现

- [x] 演出顶栏新增「目录」：章节搜索、当前章「正在演」高亮、已读章标记，打开时自动滚到当前章，点一章直接跳转。
- [x] 演出底栏扩为六项：回看、自动、快进、生图、声景、更多。
- [x] 「生图」按当前这一屏已出现的原文取词；打开弹层前停自动与配音，支持查看进度、取消、重新生成、改提示词重画。
- [x] 舞台生图结果写入本书插图，沿用现有 `IllustrationRepository` 与生图工作台，不建第二套数据。
- [x] 未配置生图服务时只给设置提示，不再打开空白面板；超时或失败在面板内显示原因。
- [x] 书籍详情主按钮下新增「沉浸演出」入口。
- [x] 设置 → 伴读与联网 → 生图 API 新增「写生图提示词的助手提示词（可选）」，上限 6000 字，可恢复内置默认。
- [x] 自定义提示词追加在固定 JSON 契约与「外貌由代码拼装」规则之后，不改变解析契约与人物外貌约束。

### 验证边界

- [x] `compileDebugKotlin` / `assembleDebug` 通过；1.9.0 已安装到 `emulator-5554`，`versionCode=95`、`versionName=1.9.0`。
- [x] `ImagePlannerInstructionTest`、`ImageConsistencyStorageTest`、`ImageReferenceCacheTest` 通过。
- [x] 模拟器实测：详情页「沉浸演出」可进入；顶栏「目录」可搜索、跳章、标已读与当前章；底栏六键正常。
- [x] 模拟器实测：对白气泡显示波纹朗读键、旁白不显示（1.8.2 功能回归）。
- [x] 模拟器实测：未配置生图服务时点「生图」只出现设置提示，无空白面板。
- [x] 模拟器实测：自定义助手提示词可输入、离开页面后保留、强制停止并重启后仍在、点「恢复内置默认」清空并落库为空。
- [ ] 真实生图出图、超时提示真实触发、生成中取消：当前模拟器没有配置生图 API，未发起付费请求，未伪造结果。
- [ ] 双栏、空白页、图片页、批注、链接等舞台边界场景，以及无 Key 时降级系统 TTS，尚未逐项实测。

## 12. 体验修复：生图与朗读互不打断（1.9.1）

日期：2026-12-05  
版本：`1.9.1` / versionCode `96`；Room schema 不变。

### 已实现

- [x] 点句朗读与生图拆成独立任务；朗读、换音色、停止播放不再取消正在生成的图。
- [x] 演出底栏「生图」的转圈改由 `isImageWorking` 驱动，不再因语音合成误转圈。
- [x] 收起生图面板只折叠，不丢弃结果；后台画完提示「这一屏的画好了」。
- [x] 同一屏已有图时再点「生图」直接复看，不重复付费；生成中再点只查看进度。
- [x] 生图设置项说明明确：自定义助手提示词对生图工作台、演出生图和封面生成都生效。

### 验证边界

- [x] `assembleDebug` 通过；1.9.1 已安装到 `emulator-5554`，`versionCode=96`、`versionName=1.9.1`。
- [x] 模拟器实测：书籍详情「沉浸演出」可进入；底栏六键正常；未配置生图时点「生图」只出现设置提示。
- [x] 模拟器实测：生图 API 页显示新的作用范围说明；输入自定义提示词后离开再进入，内容仍在。
- [ ] 真实生图出图、超时提示、生成中取消、同屏防重复付费：模拟器未配置生图服务，未发起付费请求。
- [ ] 双栏、空白页、图片页、批注、链接等舞台边界，以及无 Key 降级系统 TTS，尚未逐项实测。

## 13. 体验补全：演出手势引导与全屏工具栏（1.9.2）

日期：2026-12-05  
版本：`1.9.2` / versionCode `97`；Room schema 不变。

### 已实现

- [x] 第一次进入沉浸演出时显示一次性手势引导：点按下一拍、长按快进、上滑回看、下滑退出。
- [x] 引导点「知道了」或点旁边收起，并写回 `StageSettings.guideSeen`；之后不再出现。
- [x] 全屏演出下顶栏与底栏在 3 秒不碰后自动淡出，点屏幕继续读时顺手收起。
- [x] 上滑先呼出工具栏，再上滑才打开回看；第一次自动收起时轻提示「上滑呼出工具栏」，仅提示一次。

### 验证边界

- [x] `assembleDebug` 通过；1.9.2 已安装到 `emulator-5554`，`versionCode=97`、`versionName=1.9.2`。
- [x] 模拟器实测：首次进入演出弹出手势引导，关闭后重启并再次进入不再出现。
- [x] 模拟器实测：全屏演出工具栏 3 秒后淡出；上滑呼出；点屏幕推进一拍并收起工具栏。
- [x] 模拟器实测：对白气泡波纹键仍在，旁白不显示；点一句进入朗读激活态。
- [ ] 双栏、空白页、图片页、批注、链接等舞台边界，以及无 Key 降级系统 TTS，尚未逐项实测。

## 14. 增量迭代：素材工作台与提示词词库（1.10.0）

日期：2026-12-05  
版本：`1.10.0` / versionCode `99`；Room schema 升到 38。

### 已实现

- [x] 工作台新增「素材」页签：名称、分类、适用书籍、最终提示词、避免出现；支持搜索与分类筛选，新建与编辑同页完成。
- [x] 正向提示词输入框下方显示词库联想，优先显示中文 `label`，点击插入实际 `tag`。
- [x] 提示词高级区新增「管理词库」：导入 CSV / TSV / TXT / JSON 标签包，展示条数与来源，可按包启停与卸载。
- [x] 词库只在本机用于补全输入，不进入生图请求，也不作为模型上下文发送。
- [x] 修复带 BOM 的 CSV 首列表头识别失败、整包解析为空的问题。
- [x] 修复标签末尾引号被误保留的问题；引号包裹与 `""` 转义按 CSV 标准解析。
- [x] 作品概览新增格式分布（PNG / JPG / WebP / OTHER）。
- [x] 批量模式新增「导出所选原图」：选择目标文件夹后逐张复制，分别提示全部成功、部分成功、全部失败。

### 验证边界

- [x] `compileDebugKotlin` / `assembleDebug` 通过；1.10.0 已覆盖安装到 `emulator-5554`，`versionCode=99`、`versionName=1.10.0`，旧数据正常，数据库迁移未崩溃。
- [x] `LexiconImportTest`、`StudioWorkbenchTest`、`StyleEditorViewModelTest` 共 24 个用例通过。
- [x] 模拟器实测：工作台六页签可见；素材页搜索、分类筛选、新建素材页字段与保存入口正常。
- [x] 模拟器实测：实际导入 5 条标签的 CSV 词库，页面显示导入条数、来源与卸载入口；提示词输入 `long` 出现「长发 / long_hair」联想，点击后插入 `long_hair`。
- [ ] 格式分布文案与「导出所选原图」：作品页当前无图，未实际看到分布文案，也未走完系统目录选择与复制流程。
- [ ] 真实生图出图、超时与取消：未重复发起付费请求。
- [ ] 双栏、空白页、图片页、批注、链接等边界，以及无 Key 降级系统 TTS，尚未逐项实测。

## 15. 增量迭代：演出对白点读与详情页入口（1.11.0）

日期：2026-12-05  
版本：`1.11.0` / versionCode `100`；Room schema 保持 39。

### 已实现

- [x] 演出对白气泡右下角新增五根声波小按钮，点一句读一句；旁白与动作描写不显示。
- [x] 朗读中按钮转朱砂色并叠加呼吸圈，再点停止；换句与退出演出自动停，单句互斥。
- [x] 「演出设置 › 声景 › 对白朗读键」可整组关闭，开关写入 `StageSettings` 并在下次进入沿用。
- [x] 书籍详情页新增「沉浸演出」入口，可直接进入当前章的全屏舞台。
- [x] 生图提示词助手支持自定义提示词，留空回落内置默认；固定 JSON 契约与人物外貌规则不变。
- [x] 自定义助手提示词对生图工作台、演出生图与封面生成统一生效。
- [x] 演出与生图设置中的硬编码中文改为字符串资源，补齐 `values-en`；硬编码基线未放宽。

### 验证边界

- [x] `assembleDebug` 通过；1.11.0 已覆盖安装到 `emulator-5554`，`versionCode=100`、`versionName=1.11.0`。
- [x] `HardcodedTextRatchetTest` 通过；`core.media` 与舞台相关单测通过。
- [x] 模拟器实测：书籍详情页出现「沉浸演出」入口并可进入舞台。
- [x] 模拟器实测：只有对白气泡带波纹按钮，旁白无按钮；点按钮进入朗读激活态并实际输出音频，再点停止。
- [x] 模拟器实测：关闭「对白朗读键」后按钮整组消失，重新打开后恢复。
- [ ] 换句自动停、退出演出自动停：代码已实现，未单独实测。
- [ ] 双栏、空白页、图片页、批注、链接等舞台边界，以及无 Key 降级系统 TTS，尚未逐项实测。
- [ ] 素材页三入口、宏规则页、通道页、自定义词条页、内置词库安装：未逐项实测。
- [ ] 真实生图出图、超时与取消：未重复发起付费请求。

### 发布产物

- [x] `dist/mozhi-1.11.0-vc100-debug.apk`
- [x] `dist/RELEASE_NOTES.md`、`dist/screenshots/`、`dist/SHA256SUMS.txt`

## 16. 增量迭代：预设整包导入/导出（1.12.0）

日期：2026-12-05  
版本：`1.12.0` / versionCode `101`；Room schema 保持 39。

### 已实现

- [x] 工作台新增「预设」页签：一个 JSON 包导出/导入素材、宏规则、提示词通道、词库（含词条）、画风模板与提示词库。
- [x] 包内不含图片二进制、API Key、数据库主键与 bookId；素材服装绑定、提示词画风关联改存名称，导入时按名称重建。
- [x] 导入单事务写入，失败不留半套数据；单包上限 32 MB，超限直接拒绝。
- [x] 重名策略：素材/词库/画风/提示词追加序号；宏规则按（类型, 名称）、通道按名称、提示词按（正向, 反向）判重后跳过。
- [x] 导出走系统「另存为」，默认文件名带日期；导入走系统文件选择器，结果在页内提示并可关闭。
- [x] 新增 `StudioPresetCodecTest`：往返编解码、空文本、错 format、版本过新、坏 JSON、重名追加序号。

### 验证边界

- [x] `compileDebugKotlin` 通过；`StudioPresetCodecTest`、`HardcodedTextRatchetTest`、`LocalizationResourceParityTest` 通过。
- [x] `assembleDebug` 通过；1.12.0 已覆盖安装到 `emulator-5554`，`versionCode=101`、`versionName=1.12.0`。
- [x] 模拟器实测：预设页可见，导出真实落盘为 JSON，导入后素材/词库/画风/提示词在对应页签出现，重名出现 ` (2)` 后缀。
- [ ] 跨设备导入（另一台机器无同名词库/画风）未实测。
- [ ] 32 MB 上限与损坏文件的实际选择器路径未逐项实测（编解码异常分支已有单测覆盖）。
- [ ] 真实生图出图、超时与取消：未重复发起付费请求。

### 发布产物

- [x] `dist/mozhi-1.12.0-vc101-debug.apk`
- [x] `dist/RELEASE_NOTES.md`、`dist/screenshots/`、`dist/SHA256SUMS.txt`

## 17. 增量迭代：NovelAI 中转接入与测试按钮修复（1.12.1）

日期：2026-12-05  
版本：`1.12.1` / versionCode `102`；Room schema 保持 39。

### 已实现

- [x] `openAiCompatibleBase()`：裸域名且端点首段属于 OpenAI 标准根（`images`/`audio`/`chat`/`embeddings`/`models`/`responses`/`rerank`/`completions`）时自动补 `/v1`；已带路径与服务商自有路径（GMI 请求队列）保持原样；官方 NovelAI 走 `skipVersionPrefix`。
- [x] NovelAI 方言（`nai-diffusion-*`）请求体强制 `response_format = "b64_json"`；`count > 1` 时逐张发 `n=1`，规避中转 `n 只接受 1`。
- [x] 修复「生图 API」页底部未避让系统导航栏导致「测试生成」被遮挡、点击落到返回键的问题。

### 验证边界

- [x] `OpenAiMediaClientTest` 13 项通过，含新增 `novelAiRelayRequestsOneImageAtATimeAndForcesBase64`、`bareRelayBaseGetsV1Prefix`、`baseWithExistingPathKeepsV1Unchanged`。
- [x] `assembleDebug` 通过；1.12.1 覆盖安装到 `emulator-5554`。
- [x] 中转实测：`POST https://api.cunzaijiang.cn/v1/images/generations`，`nai-diffusion-4-5-full`，`832x1216`、`1216x832`、`1024x1024`、`1024x1536` 均 200，单张约 8–10 秒，返回真实 PNG。
- [x] App 内「生图 API › 测试生成」真实出图成功，提示「测试成功：nai-diffusion-4-5-full」，结果图正常显示。
- [ ] 工作台批量插图、演出生图、封面生成走该中转未逐条实测。
- [ ] 官方 NovelAI 端点（`image.novelai.net` 压缩包形态）本版未实测。

### 发布产物

- [x] `dist/mozhi-1.12.1-vc102-debug.apk`（62,016,251 字节）、`dist/RELEASE_NOTES.md`、`dist/TEST_REPORT.md`、`dist/screenshots/image-api-nai45-app.png` 与 `dist/SHA256SUMS.txt` 已生成并校验。
- [x] Debug 签名，未配置 release 密钥；不可作为正式分发包。

## 18. 增量迭代：图像储存与生成参数（1.13.0）

日期：2026-12-05
版本：`1.13.0` / versionCode `103`；Room schema 保持 39。

### 已实现

- [x] 工作台新增「储存」页签：原始格式、PNG 无损、WebP 高画质、WebP 标准、JPEG 高画质、JPEG 标准六档保存格式。
- [x] 原始格式原样保存服务端字节；PNG 直通已是 PNG 的图片；JPEG 自动铺白底；WebP 有损编码在 Android 11 以下回退旧常量。
- [x] 「写入生成参数」默认开启：PNG 写 `tEXt` / `iTXt`，WebP 与 JPEG 写 EXIF；原图已有参数时不覆盖。
- [x] 参数文本采用 A1111 兼容布局，CFG 按 `5.5` 而非 `5.50` 输出。
- [x] 储存页展示本书作品总占用与按格式统计，没有作品时显示空状态。
- [x] 只影响之后生成的新图，已有作品不做批量重编码。

### 验证边界

- [x] `compileDebugKotlin`、`assembleDebug` 通过；1.13.0 已覆盖安装到 `emulator-5554`，`versionCode=103`、`versionName=1.13.0`。
- [x] `ImageStorageTranscoderTest`、`ImageMetadataWriterTest`、`ImageGenerationParametersTest` 共 14 项通过；`HardcodedTextRatchetTest`、`LocalizationResourceParityTest` 通过。
- [x] 模拟器实测：储存页六档格式、「写入生成参数」开关、本书占用与空状态均正常显示。
- [x] 模拟器实测：切换到「WebP 高画质」后提示即时出现；重启应用再进入，选择仍保留。
- [ ] 真实生图落盘后的格式与参数写入：未重复发起付费请求。
- [ ] WebP 元数据写入与 JPEG EXIF 的实际看图器回读：单测覆盖，未在设备上逐档实测。
- [ ] 双栏、空白页、图片页、批注、链接等舞台边界，以及无 Key 降级系统 TTS，尚未逐项实测。

### 发布产物

- [x] `dist/mozhi-1.13.0-vc103-debug.apk`
- [x] `dist/RELEASE_NOTES.md`、`dist/TEST_REPORT.md`、`dist/screenshots/storage.png` 与 `dist/SHA256SUMS.txt`
- [x] Debug 签名，未配置 release 密钥；不可作为正式分发包。

## 19. 增量迭代：正文档案提取（1.14.0）

日期：2026-12-05
版本：`1.14.0` / versionCode `104`；Room schema 保持 39。

### 已实现

- [x] 生图工作台「素材」页新增「从正文提取档案」，扫描当前章前 20,000 字的 `<character>` / `<outfit>` 块。
- [x] 解析名称、别名、专属触发词、描述、绑定服装与分层部位；支持 Markdown 列表、加粗键名、反引号值与占位值忽略。
- [x] 部位键归一化补齐常见别名：`face` 接受「眼睛 / 眼眸」，服装 `top` 接受 `upper`，`bottom` 接受 `lower`。
- [x] 候选档案卡片显示类型、名称、别名、部位数与绑定服装，提供新建、覆盖、只补空缺三种导入方式。
- [x] 覆盖用档案非空字段替换；只补空缺只填原有素材的空白说明、触发词与部位；别名在所有方式下取并集。
- [x] 角色档案的绑定服装按名称解析为当前素材库中的服装 id；新建素材强制写入当前 bookId。
- [x] 新增 `MaterialArchiveExtractorTest` 12 项，覆盖解析、占位值、未闭合块、分层语法与三种合并策略。

### 验证边界

- [x] `MaterialArchiveExtractorTest` 12 项通过；`HardcodedTextRatchetTest`、`LocalizationResourceParityTest` 通过。
- [x] `assembleDebug` 通过；1.14.0 已覆盖安装到 `emulator-5554`。
- [x] 设备上实测：含 `<character>` / `<outfit>` 块的测试书导入后提取出 2 条候选，别名、2 个部位与绑定服装显示正确。
- [x] 设备上实测：「新建」导入服装与角色成功，卡片分别显示「服装 / 仅本书」与「人物 / 仅本书」；角色编辑页的分层部位、触发词、别名、备注均写入正确。
- [x] 数据库核对：角色 `boundOutfitIds` 指向服装 id；重启应用后素材仍在。
- [ ] 「覆盖」「只补空缺」两种导入方式在设备上的交互未实测（单测覆盖）。
- [ ] 未闭合档案块、超长真实书籍的提取未在设备上实测（单测覆盖未闭合块）。

### 发布产物

- [x] `dist/mozhi-1.14.0-vc104-debug.apk`
- [x] `dist/RELEASE_NOTES.md`、`dist/screenshots/` 与 `dist/SHA256SUMS.txt`
- [x] Debug 签名，未配置 release 密钥；不可作为正式分发包。

## 20. 增量迭代：NovelAI 中转竖图尺寸（1.15.0）

日期：2026-12-05
版本：`1.15.0` / versionCode `105`；Room schema 保持 39。

### 已实现

- [x] 服务商为「OpenAI 兼容 · 生图端点」且模型为 `nai-diffusion-*` 时，尺寸下拉改用 NovelAI 尺寸表。
- [x] 竖版 `832x1216` 置顶并作为留空默认值，另含 `1216x832`、`1024x1024`、`1024x1536`、`1536x1024`。
- [x] `effectiveSize` 与下拉共用 `sizeOptions()`，避免显示值与请求值不一致。
- [x] 该组合的尺寸说明改为「留空用 832x1216；该中转通常只透传尺寸，负面词、步数、CFG 与 seed 不生效」。
- [x] 普通模型（`gpt-image-1` 等）的尺寸表与默认值不变；服务商选 NovelAI 的链路不变。
- [x] 新增 `novelAiModelOnRelayOffersPortraitSizes`、`ordinaryModelKeepsOpenAiSizesAndIsNotRelay` 两个用例。

### 验证边界

- [x] `ImagePromptDialectTest`、`ImagePromptComposerTest` 通过；`assembleDebug` 通过。
- [x] 1.15.0 已覆盖安装到 `emulator-5554`，`versionCode=105`、`versionName=1.15.0`。
- [x] 设备上实测：生图 API 页尺寸下拉出现 `832x1216`、`1216x832` 等五项，默认显示 `832x1216`，说明文案正确。
- [x] 设备上实测：点「测试生成」显示「测试成功：nai-diffusion-4-5-full」，请求按 832x1216 走通。
- [ ] 生成结果在生图工作台、演出生图与封面三处的竖图落盘效果未逐项复核。
- [ ] 该中转对负面词、步数、CFG、seed 的实际丢弃行为只在 1.14.0 用网关直连验证过，本轮未重复探测。

### 发布产物

- [x] `dist/mozhi-1.15.0-vc105-debug.apk`
- [x] `dist/RELEASE_NOTES.md`、`dist/TEST_REPORT.md`、`dist/screenshots/image-api-nai45-app.png`、`dist/screenshots/image-api-nai45-success.png` 与 `dist/SHA256SUMS.txt`
- [x] Debug 签名，未配置 release 密钥；不可作为正式分发包。

## 21. 增量迭代：内置预设库（1.16.0）

日期：2026-12-05
版本：`1.16.0` / versionCode `106`；Room schema 保持 39。

### 已实现

- [x] 生图工作台「预设」页新增「内置预设库」，随安装包附带 6 组资料，来源为 ST-DrawAssistant 社区配置的整理版。
- [x] 六组：故事插画 · 三种写法（3 条提示词通道）、素材创作规范（1 条通道）、样例角色与服装（1 角色 + 2 套服装）、画风 · 标签模型（4 条）、画风 · 自然语言模型（4 条）、画风 · NovelAI V4.5（3 条）。
- [x] 每张卡片显示标题、说明与「通道 / 素材 / 画风」数量，并提供「安装」按钮。
- [x] `StudioLibraryRepository.installBuiltinPreset(packId)` 在单事务内写入通道、素材、画风；角色绑定服装按名称解析为本次新建的服装 id。
- [x] 按名称去重：同名通道、素材、画风一律跳过，不覆盖用户已编辑的内容；重复安装不生成 `(2)` 副本。
- [x] 安装结果汇总为「已安装：通道 %d、素材 %d、画风 %d；跳过 %d 条」，全部存在时提示「这组资料已全部存在，无需重复安装」。
- [x] 未安装时不写入任何数据，行为与 1.15.0 一致；本轮不新增数据库字段。

### 验证边界

- [x] `BuiltinStudioPresetsTest`、`StudioPresetCodecTest`、`HardcodedTextRatchetTest`、`LocalizationResourceParityTest` 通过；`assembleDebug` 通过。
- [x] 1.16.0 已覆盖安装到 `emulator-5554`，`versionCode=106`、`versionName=1.16.0`。
- [x] 设备上实测：书籍详情 →「插图」→ 完整工作台 → 标签栏横滑到「预设」，页面显示「内置预设库」标题与 6 组卡片，数量文案正确。
- [x] 设备上实测：点「故事插画 · 三种写法」安装后，`studio_prompt_channels` 由 4 条增至 5 条，新增「画面规范 · NovelAI 分块」且 `builtin=1`；同名两条按预期跳过。
- [x] 设备上实测：再次点同一组安装，通道数仍为 5 条，未出现 `(2)` 副本。
- [ ] 「素材创作规范」「样例角色与服装」「画风」四组的安装与绑定关系未在设备上逐组点击（单测覆盖数据结构）。
- [ ] 安装中途失败的回滚未做故障注入验证。

### 发布产物

- [x] `dist/mozhi-1.16.0-vc106-debug.apk`
- [x] `dist/RELEASE_NOTES.md`、`dist/TEST_REPORT.md`、`dist/screenshots/presets-top.png`、`dist/screenshots/presets-bottom.png` 与 `dist/SHA256SUMS.txt`
- [x] Debug 签名，未配置 release 密钥；不可作为正式分发包。

## 22. 增量迭代：生图工作台入口精简（1.16.0）

日期：2026-12-05
版本：`1.16.0` / versionCode `106`；Room schema 保持 39。

### 已实现

- [x] 精简工作台重复入口：词库页移除「宏规则」「提示词通道」「自定义词条」三个重复按钮，素材页成为三者的唯一管理入口。
- [x] 生成面板移除重复的「编排镜头与提示词」按钮，保留「重新生成提示词」与「打开提示词库」两条职责清晰的路径。
- [x] 工作台底栏跟随当前页签：作品页显示「新插图」，画风页显示「试一张 / 使用此画风」，其余页签不再显示无关主操作。
- [x] 工作台根页隐藏重复的关闭 X；仅在打开作品详情或进入子页时保留关闭入口，返回路径由页面标题栏统一承担。
- [x] 修正返回路径：人物形象页返回人物页签；画风与画风编辑器返回各自来源页；词库子页返回打开时的素材页。
- [x] 在画风页签内应用模板后停留在画风页签，不再跳进生成面板；保存画风同样只在编辑器内触发返回。
- [x] 保留预设库与「预设」「储存」页签，不修改 `StudioPresetPage.kt`、`BuiltinStudioPresets.kt`、`StudioLibraryRepository.kt` 及既有 `StudioActions` 接线。
- [x] NovelAI 固定正面提示词的标题与说明迁入中英文资源，消除新增硬编码文案。

### 验证边界

- [x] 目标测试共 51 项通过，覆盖工作台视觉、返回路径、预设编解码、素材档案提取、队列与本地化检查。
- [x] `assembleDebug` 通过，Debug APK 生成于 `app/build/outputs/apk/debug/app-debug.apk`。
- [x] 新增回归用例：底栏随页签变化、素材页独占词库入口、人物返回页签、词库子页返回来源、画风模板应用不跳页。
- [ ] 完整设备视觉走查未逐页完成；建议从书籍详情进入插图工作台，依次核对作品、素材、画风、预设、储存五个页签及返回路径。

## 23. 增量迭代：词库页签与统计页（1.17.0）

日期：2026-12-05
版本：`1.17.0` / versionCode `107`；Room schema 保持 39。

### 已实现

- [x] `WorkbenchTab` 增加 `LEXICON` 与 `INSIGHTS`，标签栏变为 10 个页签：作品、提示词、素材、画风、人物、词库、队列、预设、统计、储存。
- [x] 「词库」升级为工作台一级页签，直接复用原有 `lexiconPage`，导入词库、安装内置词库与分片列表行为不变。
- [x] 词库页顶部新增 `lexicon-overview` 概览卡：分片数、标签总数、已启用分片数，并提供「自定义词条（N）」入口。
- [x] 新增 `StudioInsightsPage.kt`：运行概览 6 卡、7 日每日出图柱状趋势、队列状态、本书存储占用、最近 12 条任务。
- [x] 统计口径为「打开页面时从本机作品与队列现算」，不新增数据表，不记录事件，不上传数据。
- [x] 队列拆分修正为「完成 + 失败 + 待处理（含生成中）= 队列总数」，三项之和与总数一致。
- [x] 统计页无队列记录时不渲染「最近任务」标题；无已结束任务时成功率显示「暂无」。
- [x] 中文资源补齐统计页 21 条 key 与词库概览 5 条 key；英文资源成对补齐，占位符一致。
- [x] 新增 `StudioWorkbenchTest` 的 6 个用例：今日/近 7 日、7 日窗口边界、成功率、无结束任务、空数据、最近 12 条倒序。

### 验证边界

- [x] `StudioWorkbenchTest`、`LocalizationResourceParityTest`、`HardcodedTextRatchetTest` 通过；`assembleDebug` 通过。
- [x] 1.17.0 已覆盖安装到 `emulator-5554`，`versionCode=107`、`versionName=1.17.0`。
- [x] 设备上实测：书籍详情 →「插图」→ 工作台标签栏初始含「词库」，横滑后含「队列 / 预设 / 统计 / 储存」。
- [x] 设备上实测：词库页概览卡显示「2 词库分片 / 0 标签总数 / 2 已启用」，「自定义词条（0）」按钮与分片列表正常。
- [x] 设备上实测：统计页 6 张概览卡、11/29–12/05 共 7 天趋势、队列空态与「本书作品共占 0 B」均正常渲染。
- [ ] 设备上无已生成插图与队列任务，统计页非零数字、成功率百分比与最近任务列表仅由单测覆盖。
- [ ] 「打开队列」按钮与「自定义词条」入口未在设备上点击跳转。

### 发布产物

- [x] `dist/mozhi-1.17.0-vc107-debug.apk`
- [x] `dist/RELEASE_NOTES.md`、`dist/TEST_REPORT.md`、`dist/screenshots/bookshelf.png`、`dist/screenshots/workbench-tabs.png`、`dist/screenshots/lexicon-tab.png`、`dist/screenshots/insights-tab.png`、`dist/screenshots/insights-bottom.png` 与 `dist/SHA256SUMS.txt`
- [x] Debug 签名，未配置 release 密钥；不可作为正式分发包。

## 24. 增量迭代：作品灯箱与同位置历史对比（1.18.0）

日期：2026-12-05
版本：`1.18.0` / versionCode `108`；Room schema 保持 39。
来源：对齐 `ST-DrawAssistant` 缺口 1（作品全屏预览 + 同位置历史对比）。

### 已实现

- [x] `StudioLightbox.kt`：全屏黑底灯箱，1–4 倍缩放与拖动，顶栏关闭 / 标题 / 张数 / 收藏，底栏历史缩略条、左右箭头、复位缩放、作品详情、导出。
- [x] `StudioWorkbench.kt` 新增 `historyAt`、`historyIndex`、`historyStep`：按 `chapterIndex + charOffset` 分组，任一为空时只含自己；箭头循环。
- [x] `ImageStudioViewModel` 增加 `workbenchLightbox` 状态与 `openLightbox` / `closeLightbox` / `lightboxSelect`，画廊刷新、删除、清理、收藏、切页时同步校正，记录消失自动关闭。
- [x] `StudioWorkbenchPage` 作品卡单击改为打开灯箱，长按批量选择行为不变。
- [x] 灯箱文案 11 个 key 写入 `values` 与 `values-en` 的 `image_consistency.xml`，占位符一致。
- [x] 新增 `StudioWorkbenchTest` 4 个用例：分组、锚点缺失、当前索引、循环步进。

### 验证边界

- [x] `StudioWorkbenchTest`、`LocalizationResourceParityTest`、`HardcodedTextRatchetTest` 通过；`assembleDebug` 通过。
- [x] 1.18.0 已覆盖安装到 `emulator-5554`，`versionCode=108`、`versionName=1.18.0`。
- [x] 设备实测：作品页点卡片进入全屏灯箱，顶栏「作品灯箱」、关闭、收藏与底栏「作品详情」「导出」正常。
- [x] 设备实测（受控同锚点数据）：底栏显示「同一处历史」两张缩略图，顶栏「第 2 / 2 张」，右箭头切到「第 1 / 2 张」，左箭头循环回「第 2 / 2 张」。
- [x] 受控测试记录与临时图片、SQL 文件已清理，设备仅保留原有插图记录。
- [ ] 双指缩放、放大拖动、收藏 / 详情 / 导出按钮未在设备上逐个点击验证。
- [ ] 灯箱内删除或清理导致自动关闭的路径未在设备上触发。
- [ ] 真实连续重绘产生多版作品的历史分组未走查，本轮使用受控数据验证。

### 本轮不做

- [ ] 局部重绘（inpaint）与多生图后端切换：属于 `ST-DrawAssistant` 缺口 2、3，本轮不实现。

### 发布产物

- [x] `dist/mozhi-1.18.0-vc108-debug.apk`
- [x] `dist/RELEASE_NOTES.md` 追加 1.18.0 段、`dist/TEST_REPORT.md` 更新、`dist/screenshots/lightbox.png`、`dist/screenshots/history-lightbox.png` 与 `dist/SHA256SUMS.txt` 追加
- [x] Debug 签名，未配置 release 密钥；不可作为正式分发包。

## 25. 增量迭代：NovelAI 生图可靠性（1.18.1）

日期：2026-12-05
版本：`1.18.1` / versionCode `109`；Room schema 保持 39。

### 已实现

- [x] NovelAI 官方宿主继续走 `/ai/generate-image` ZIP；OpenAI 兼容中转改走 `/images/generations`，自动补 `/v1`，使用平铺提示词、`n=1`、`b64_json`。
- [x] 多图请求由客户端逐张生成；`500 / 502 / 503 / 504` 最多尝试 3 次，700 ms、1400 ms 退避，最终失败给出可操作提示。
- [x] 修复 `channel` 子串触发「Han 字符」误判；仅识别真正的 Han 拒绝文本。
- [x] NovelAI 正向与负面提示词均在发请求前拦截中文，并通过对话模型转换为英文；NovelAI 使用 Danbooru tags，其他后端使用自然语言。
- [x] 提示词约 1000 字符截断；尺寸按 64 对齐、单边不超过 2048、面积不超过 1536×2048。
- [x] 生图 HTTP 读写超时提升到 180 秒。
- [x] 修复 Gemini / Grok 空尺寸列表崩溃；自定义提示词助手在固定返回契约后追加要求。
- [x] 新增 `AiErrorTest`、`NovelAiImageClientTest` 中转 / 中文拦截 / 截断 / 尺寸 / 5xx 重试用例，并补充提示词助手契约与提示词方言测试。

### 验证边界

- [x] 定向单测、硬编码文案棘轮与中英文资源一致性测试通过。
- [x] `assembleDebug`、模拟器覆盖安装与版本号检查通过。
- [x] OpenAI 兼容中转真实烟测：`nai-diffusion-4-5-full` 英文 tags 返回 HTTP 200 与 1 张 `b64_json`；中文提示词返回 HTTP 400，应用会在请求前拦截。
- [ ] 官方 NovelAI 端点未实测。
- [ ] Gemini、Grok、SD-WebUI、ComfyUI 未实测。
- [ ] 未复现持续 500 的上游服务；重试与最终错误由单测覆盖。

### 本轮不做

- [ ] 不新增生图工作台功能，只收尾本轮可靠性修复与交付产物。

### 发布产物

- [x] `dist/mozhi-1.18.1-vc109-debug.apk`
- [x] `dist/RELEASE_NOTES.md` 前插 1.18.1 段、`dist/TEST_REPORT.md` 前插本轮报告、`dist/SHA256SUMS.txt` 追加
- [x] Debug 签名，未配置 release 密钥；不可作为正式分发包。

## 26. 增量迭代：NovelAI 生图可靠性收尾（1.18.2）

日期：2026-12-06
版本：`1.18.2` / versionCode `110`；Room schema 保持 39。

### 已实现

- [x] `500 / 502 / 503 / 504` 与 `429` 最多尝试 4 次，使用 600 / 1200 / 2400 ms 指数退避并加入轻微抖动；尊重 `Retry-After`，上限 15 秒。
- [x] 模型不存在（`model_not_found`、`No available channel for model ...`）快速失败，不再空耗重试。
- [x] 中转返回 `200 + data: []` 时自动重试一次；兼容 `error` 为对象或字符串，以及顶层 `code / message` 错误。
- [x] Han / 英文限制识别扩展：`Han 字符`、`Han characters`、`Chinese characters`、`only English`、`must be English`、`non-ASCII` 等；明确排除 `channel`、`enhance` 误判。
- [x] 中文检测改为 Unicode Han Script 判断，覆盖扩展区汉字。
- [x] 中文提示词模型兜底：主对话 → 阅读翻译 → 批量任务；全部缺失时给出「设置 → AI 服务 → 模型分配 → 主对话」路径与手填英文 tags 建议。
- [x] 生图 API 测试结果支持长文案换行，不再挤压按钮。

### 验证边界

- [x] 定向单测 41 项全部通过，0 失败、0 错误、0 跳过。
- [x] `assembleDebug` 通过；`adb install -r` 覆盖安装成功。
- [x] 包信息确认为 `versionName=1.18.2`、`versionCode=110`、`minSdk=26`、`targetSdk=37`。
- [x] 应用内真实中转测试生成成功：`nai-diffusion-4-5-full`，测试图片正常显示。
- [x] 中文提示词在无对话模型时显示清晰引导，截图已归档。
- [ ] 官方 NovelAI 端点未实测。
- [ ] Gemini、Grok、SD-WebUI、ComfyUI 未实测。
- [ ] 真实对话模型的中文 → 英文提示词转换未实测。
- [ ] 未复现线上持续 500；重试与最终错误由单测覆盖。

### 发布产物

- [x] `dist/mozhi-1.18.2-vc110-debug.apk`
- [x] `dist/RELEASE_NOTES.md` 前插 1.18.2 段、`dist/TEST_REPORT.md` 前插本轮报告、`dist/SHA256SUMS.txt` 追加
- [x] `dist/screenshots/image-api-nai45-1.18.2.png`、`dist/screenshots/image-prompt-guide-1.18.2.png`
- [x] Debug 签名，未配置 release 密钥；不可作为正式分发包。

## 27. 增量迭代：阅读体验五项联动（1.19.0）

日期：2026-12-06
版本：`1.19.0` / versionCode `111`；Room schema 保持 39。

### 已实现

- [x] 选区工具栏逐项配置：每个操作可独立选择「在第一排显示」或「收进更多」，不再固定五项；配置持久化，并修正未选中项仍显示「在第一排显示」的副标题。
- [x] 点句朗读新增「只读角色对白」：只命中引号或破折号对白，旁白不触发合成；可脱离主开关单独开启。
- [x] 正文插图准入：本章新生成插图完成后立即排入正文；进入本章前已有且位于当前页或已读位置的插图继续保留为按钮，避免阅读中的文字跳动。
- [x] 演出模式监听本书插图库，新图完成后重编译当前章并尽量保持阅读位置。
- [x] 人物资料新增「同步到角色音色」，同步姓名、别名与性别并保留已有音色；人物卡菜单新增「绑定音色」，直接定位到本书角色编辑。

### 验证边界

- [x] 定向单测 17 项通过，0 失败、0 错误、0 跳过。
- [x] `assembleDebug` 通过；`emulator-5554` 覆盖安装与冷启动通过。
- [x] 包信息：`versionName=1.19.0`、`versionCode=111`、`minSdk=26`、`targetSdk=37`。
- [x] 设备实测：选区工具栏关闭「复制」后，复制从首排消失；设置重启后保留。
- [x] 设备实测：只开「只读角色对白」时点旁白不触发朗读；两个开关都开后点对白出现「正在合成语音…」浮条与说话人、换音色、取消。
- [x] 设备实测：人物资料同步显示「已同步 1 位人物到角色音色」；人物卡「绑定音色」可进入角色编辑并定位该人物。
- [ ] 新插图即时排入正文仅有 `EmbeddedArtAdmissionTest` 覆盖，未做 UI 实测。
- [ ] 演出模式新图即时刷新未做 UI 实测。
- [ ] 点句朗读只验证到合成浮条出现，未用耳朵确认最终音频内容。

### 发布产物

- [x] `dist/mozhi-1.19.0-vc111-debug.apk`
- [x] `dist/RELEASE_NOTES.md` 前插 1.19.0 段、`dist/TEST_REPORT.md` 前插本轮报告、1.19.0 截图与 `dist/SHA256SUMS.txt` 追加
- [x] Debug 签名，未配置 release 密钥；不可作为正式分发包。

## 28. 增量迭代：人物同步与开书排版收尾（1.19.1）

日期：2026-12-06
版本：`1.19.1` / versionCode `112`；Room schema 保持 39。

### 已实现

- [x] 人物资料重复同步时按稳定角色或名册顺序匹配，改名更新原角色，不再复制新角色。
- [x] 同步姓名、别名与可用性别时保留稳定 ID、音色、配音引擎、手动修改、颜色、排序与已生成音频。
- [x] 正常进入已准备完成的书籍时跳过额外的素材等待与强制重排，避免当前章节重复排版；缺少文本或排版缓存时仍走原有重载流程。
- [x] 补充人物同步保留配音与已生成音频的持久化测试。

### 验证边界

- [x] 定向单测 24 项通过，0 失败；`assembleDebug` 通过。
- [ ] 完整单测 2690 项中发现 7 项稳定既有失败：5 项旧 Room schema 迁移测试与 2 项 `ImageStudioVisualTest`；均与本轮改动无关，未在轮内修复。
- [x] `emulator-5554` 覆盖安装成功；包信息为 `versionName=1.19.1`、`versionCode=112`。
- [x] 强制停止后冷启动成功，书架空态正常渲染，日志未见应用崩溃。
- [x] 设备实测：人物 `LinYanm` 改名为 `LinYan` 后再次同步，角色稳定 ID `2`、`AI TTS · AD学姐` 与 `USER` 来源保持不变。
- [ ] 阅读流畅度未做帧级量化；本轮只验证正常开书不再触发额外的强制排版路径。
- [ ] TTS 最终音频播放未重新试听；本轮只验证角色音色字段与持久化。

### 本轮不做

- [ ] F 阶段听书页制作入口、制作页绑定进度、点句优先播成品与断点续做均不在计划内。

### 发布产物

- [x] `dist/mozhi-1.19.1-vc112-debug.apk`
- [x] `dist/RELEASE_NOTES.md` 前插 1.19.1 段、`dist/TEST_REPORT.md` 前插本轮报告、1.19.1 截图与 `dist/SHA256SUMS.txt` 追加
- [x] Debug 签名，未配置 release 密钥；不可作为正式分发包。

## 29. 增量迭代：生图与 TTS 稳定性收尾（1.20.0）

日期：2026-12-06
版本：`1.20.0` / versionCode `113`；Room schema 保持 39。

### 已实现

- [x] NovelAI 英文 tags 在请求前清理夹带的中文 / Han 字符，保留仍可用的英文片段；全中文提示词在联网前给出明确设置引导，不再把中文直发上游触发 `Han` 报错。
- [x] 固定正面词、负面词、人物提示词与 Danbooru 生成的词条统一经过 NovelAI 英文 tags 清理。
- [x] 生图中转的瞬时 `5xx` 与 `429` 最多尝试 5 次，800 ms 起指数退避并加入抖动；尊重 `Retry-After`，上限 15 秒。
- [x] 云端 TTS 合成增加 120 秒总超时，TTS HTTP 传输增加 120 秒读超时。
- [x] 点句音频下载后显示加载状态；MediaPlayer 准备与连续朗读等待增加 15 秒看门狗，避免无限缓冲。

### 验证边界

- [x] 6 套定向单测共 43 项通过，0 失败、0 错误、0 跳过：`AiErrorTest` 6、`ImagePromptSanitizerTest` 3、`MimoFishTtsClientTest` 9、`NovelAiImageClientTest` 18、`TtsHttpTransportTest` 3、`ImagePromptComposerTest` 4。
- [x] `assembleDebug` 通过；`emulator-5554` 覆盖安装成功，包信息为 `versionName=1.20.0`、`versionCode=113`、`minSdk=26`、`targetSdk=37`。
- [x] 应用内真实中转测试生成成功：服务地址 `https://api.cunzaijiang.cn`、模型 `nai-diffusion-4-5-full`，测试结果正常显示图片。
- [x] 当前环境已确认 TTS 失败会在有限时间内结束并显示网络错误，不再无限停留在「正在合成」。
- [ ] 当前测试网络无法连通 Fish Audio，云端 TTS 播放未成功实测。
- [ ] 官方 NovelAI 端点未实测。
- [ ] 真实持续 HTTP 500 未复现；瞬时重试与最终错误由 `NovelAiImageClientTest` 覆盖。
- [ ] 完整单测仍有 7 项既有稳定失败：5 项旧 Room schema 迁移测试与 2 项 `ImageStudioVisualTest`；均与本轮改动无关，未在轮内修复。

### 本轮不做

- [ ] F 阶段听书页制作入口、制作页绑定进度、点句优先播成品与断点续做均不在计划内。
- [ ] 不新增生图或 TTS 功能，只收尾可靠性修复与交付产物。

### 发布产物

- [x] `dist/mozhi-1.20.0-vc113-debug.apk`
- [x] `dist/RELEASE_NOTES.md` 前插 1.20.0 段、`dist/TEST_REPORT.md` 前插本轮报告、1.20.0 应用内生图成功截图与 `dist/SHA256SUMS.txt` 追加
- [x] Debug 签名，未配置 release 密钥；不可作为正式分发包。

## 30. 增量迭代：生图回退与书架冷启动（1.21.0）

日期：2026-12-06
版本：`1.21.0` / versionCode `114`；Room schema 保持 39。

### 已实现

- [x] NovelAI 中转 `500/502/504` 原请求最多 3 次，仍失败后切换精简请求，精简请求最多 2 次。
- [x] 精简请求只保留 `model`、`prompt`、`size`、`n`、`response_format`；提示词最多 24 个英文 tag、500 字符，移除括号、权重、换行、重复项和 Han 片段。
- [x] `429/503` 不触发精简回退；模型不存在、Han 拒绝、批量大小错误快速失败。
- [x] 混合中文 tags 按片段清理并保留英文；全中文提示词在联网前拦截；裸 `han` 与 `Han detected` 给出可操作提示。
- [x] 书架首次加载完成前显示加载态，避免空书架、`0 本` 或空态文案闪现；平板标题与侧栏计数同步等待加载。

### 验证边界

- [x] 定向单测 4 套共 38 项通过，0 失败、0 错误、0 跳过：`AiErrorTest` 7、`ImagePromptSanitizerTest` 6、`NovelAiImageClientTest` 21、`ImagePromptComposerTest` 4。
- [x] `assembleDebug` 通过；`emulator-5554` 覆盖安装成功，包信息为 `versionName=1.21.0`、`versionCode=114`、`minSdk=26`、`targetSdk=37`。
- [x] 书架冷启动验证通过，加载完成后正常显示已有书籍。
- [x] 发布产物：`dist/mozhi-1.21.0-vc114-debug.apk`、`dist/RELEASE_NOTES.md` 前插 1.21.0 段、`dist/TEST_REPORT.md` 前插本轮报告、冷启动与 401 截图、`dist/SHA256SUMS.txt` 追加。
- [ ] 应用内在线生图成功验证：当前 Key 返回 `401 API Key 无效或没有权限`，未完成。
- [ ] 官方 NovelAI 端点未实测；真实持续 `500` 未复现，回退逻辑由单测覆盖。
- [ ] 完整单测仍有 7 项既有稳定失败：5 项旧 Room schema 迁移测试与 2 项 `ImageStudioVisualTest`；与本轮改动无关，未在轮内修复。

### 本轮不做

- [ ] F 阶段听书页制作入口、制作页绑定进度、点句优先播成品与断点续做均不在计划内。
- [ ] 不新增生图或 TTS 功能，只收尾生图可靠性、书架冷启动与交付体验。

### 发布产物

- [x] `dist/mozhi-1.21.0-vc114-debug.apk`
- [x] Debug 签名，未配置 release 密钥；不可作为正式分发包。

## 31. 增量迭代：NovelAI 中转基础字段与错误上下文（1.21.1）

日期：2026-12-06
版本：`1.21.1` / versionCode `115`；Room schema 保持 39。

### 已实现

- [x] 通用中转首请求只发送 `model`、`prompt`、`size`、`n`、`response_format`，不再默认附带 `negative_prompt`、采样器、步数、相关度与 `seed`，避免基础字段不完整的中转直接返回 500。
- [x] `500/502/504` 原提示词最多尝试 2 次，仍失败后改用精简英文提示词再尝试 2 次，缩短回退等待。
- [x] `429/503` 保持普通瞬时重试；模型不存在、Han 拒绝、批量大小错误继续快速失败。
- [x] 回退耗尽时保留首次与精简请求的 HTTP 状态、上游摘要、模型名和尺寸，避免只剩最后一条模糊错误。
- [x] 错误解析支持 `error.message`、字符串 `error`、顶层 `message/code`、HTML 错误页与纯文本；HTML 去标签、压缩空白并截断。
- [x] `channel`、`enhance` 不误判为 Han 拒绝；实际 Han、非 ASCII 与中文限制仍映射为英文提示词修正说明。
- [x] 设置页在通用中转模式下隐藏不生效的高级采样参数，并说明固定提示词仍会合入 `prompt`。

### 验证边界

- [x] 定向单测 4 套共 42 项通过，0 失败、0 错误、0 跳过：`AiErrorTest` 10、`ImagePromptSanitizerTest` 7、`NovelAiImageClientTest` 21、`ImagePromptComposerTest` 4。
- [x] `assembleDebug` 通过；`emulator-5554` 覆盖安装后核对包信息、冷启动与通用中转设置页。高级采样字段已隐藏，基础字段说明已显示。
- [x] 应用内「测试生成」实际返回 `401 API Key 无效或没有权限`；直接请求 `/v1/models` 与 `/v1/images/generations` 也返回 `401 Invalid token`。
- [ ] 在线生图成功链路未完成验证；不将本地单测结果当作线上成功。
- [ ] 官方 NovelAI 端点未实测；真实持续 500 未复现，回退逻辑由单测覆盖。
- [ ] 完整单测仍有 7 项既有稳定失败：5 项旧 Room schema 迁移测试与 2 项 `ImageStudioVisualTest`；与本轮改动无关，未在轮内修复。

### 本轮不做

- [ ] F 阶段听书页制作入口、制作页绑定进度、点句优先播成品与断点续做均不在计划内。
- [ ] 不新增生图功能，只收尾 NovelAI 中转可靠性与错误可诊断性。

### 发布产物

- [x] `dist/mozhi-1.21.1-vc115-debug.apk`（62,299,471 字节）
- [x] `dist/RELEASE_NOTES.md` 前插 1.21.1 段、`dist/TEST_REPORT.md` 前插本轮报告、`dist/SHA256SUMS.txt` 追加
- [x] Debug 签名，未配置 release 密钥；不可作为正式分发包。

## 32. 增量迭代：点句翻页修复与 NovelAI 三层回退（1.22.0）

日期：2026-12-06
版本：`1.22.0` / versionCode `116`；Room schema 保持 39。

### 已实现

- [x] 点句朗读缓存未命中时同步解析当前句，只有真正命中并开始朗读才消费点击。
- [x] 旁白被「角色对白朗读」过滤、点击空白或章节已切换时，点击继续走翻页与工具栏逻辑。
- [x] `500/502/504` 回退链增加第三层：最短英文 tags，最多 12 个 tag、240 个字符。
- [x] 最短提示词请求只发送 `model`、`prompt`、`size`，移除 `n` 与 `response_format`。
- [x] 即使提示词本来就很短、精简结果与最短结果相同，仍执行核心字段请求。
- [x] 模型不存在与 Han 拒绝快速失败；`429/503` 不触发提示词降级。
- [x] 回退耗尽错误文案更新为“精简提示词、基础参数与最短提示词的自动降级重试均失败”。

### 验证边界

- [x] 5 套定向单测共 50 项通过，0 失败、0 错误、0 跳过：`AiErrorTest` 10、`ImagePromptSanitizerTest` 7、`NovelAiImageClientTest` 22、`ImagePromptComposerTest` 4、`TapSentenceResolverTest` 7。
- [x] `assembleDebug` 通过；`emulator-5554` 覆盖安装成功，包信息为 `versionName=1.22.0`、`versionCode=116`、`minSdk=26`、`targetSdk=37`。
- [x] 设备实测：两个朗读开关同时开启时，点击旁白可正常收起/呼出工具栏，右侧边缘仍能翻页。
- [x] 设备实测：点击对白出现「正在合成语音」浮条及「换音色」入口。
- [ ] 云端 TTS 最终播放未验证；只确认进入合成状态。
- [ ] 当前测试 Key 请求 `/v1/models` 返回 `401`；在线成功出图未完成验证。
- [ ] 官方 NovelAI 端点未实测；真实持续 `500` 未复现，回退逻辑由单测覆盖。
- [ ] 完整单测未在本轮重跑。

### 本轮不做

- [ ] F 阶段听书页制作入口、制作页绑定进度、点句优先播成品与断点续做均不在计划内。
- [ ] 不新增生图或 TTS 功能，只修复点句翻页冲突与收尾 NovelAI 回退。

### 发布产物

- [x] `dist/mozhi-1.22.0-vc116-debug.apk`（62,283,087 字节）
- [x] `dist/RELEASE_NOTES.md` 前插 1.22.0 段、`dist/TEST_REPORT.md` 前插本轮报告、1.22.0 截图与 `dist/SHA256SUMS.txt` 追加
- [x] Debug 签名，未配置 release 密钥；不可作为正式分发包。

## 33. 增量迭代：人物名册同步、点读默认关闭与插图定位（1.22.1）

日期：2026-12-06
版本：`1.22.1` / versionCode `117`；Room schema 保持 39。

### 已实现

- [x] 「角色与音色」优先同步人物名册；名册有档案时不再重复跑低质量角色识别。
- [x] 同步只更新姓名、别名、性别与排序，稳定 ID、音色、音频和分镜保留；清理已不在名册中的自动 `AI`/`RULE` 角色，手动角色保留。
- [x] 点句朗读与角色对白朗读默认关闭；首次点读缓存未预热时后台切句并补读当前句。
- [x] 正文旧插图按文本锚点、原文片段、显式偏移依次定位；空偏移不再落到章首。
- [x] 演出模式插图按文本锚点与原文片段定位，晚到结果排到对应句子之后执行。

### 验证边界

- [x] 3 套定向单测 14 项通过，0 失败、0 错误、0 跳过：`AudiobookCastingPersistenceTest` 3、`TapReadingSettingsTest` 4、`StagePortraitsTest` 7。
- [x] `assembleDebug` 通过；`emulator-5554` 覆盖安装成功，`versionName=1.22.1`、`versionCode=117`、`minSdk=26`、`targetSdk=37`。
- [x] 设备实测：关闭两项朗读开关后左右边缘翻页正常；强制停止并重启后开关与选区工具栏设置保留；选区工具栏及「更多」菜单正常；正文插图与演出模式插图均正常显示。
- [ ] 人物名册同步与音色保留未完成完整真机流程验证，目前仅由单测覆盖。
- [ ] 在线生图成功链路、官方 NovelAI 端点、云端 TTS 最终播放未验证。
- [ ] 完整测试套件未在本轮重跑；已知 7 项既有失败与本轮改动无关，未在轮内修复。

### 本轮不做

- [ ] F 阶段听书页制作入口、制作页绑定进度、点句优先播成品与断点续做仍不在计划内。
- [ ] 不新增功能，只修人物名册一致性、点读默认值与插图定位。

### 发布产物

- [x] `dist/mozhi-1.22.1-vc117-debug.apk`（62,299,471 字节）
- [x] `dist/RELEASE_NOTES.md` 前插 1.22.1 段、`dist/TEST_REPORT.md` 前插本轮报告、1.22.1 截图与 `dist/SHA256SUMS.txt` 追加
- [x] Debug 签名，未配置 release 密钥；不可作为正式分发包。

## 34. 增量迭代：默认对白点读、幽灵角色过滤与发布 1.22.2

日期：2026-12-06
版本：`1.22.2` / versionCode `118`；Room schema 保持 39。

### 已实现

- [x] 新安装默认开启「角色对白朗读」、关闭「点句朗读」，单击正文只读对白，旁白不发音。
- [x] 两个点读开关保持独立；全部关闭时点击正文恢复翻页或工具栏行为。
- [x] 规则识别裁掉动作、神态短语，没有可信称呼时不生成幽灵角色。
- [x] 名册同步与排序保护手动角色的稳定 ID、音色和已生成内容，派生角色单独保留。

### 验证边界

- [x] 7 套定向单测共 53 项通过，0 失败、0 错误、0 跳过：角色与点读 10 项，生图专项 43 项。
- [x] `assembleDebug` 通过；`emulator-5554` 覆盖安装成功，`versionName=1.22.2`、`versionCode=118`、`minSdk=26`、`targetSdk=37`。
- [x] 冷启动书架、点读开关状态、关闭点读后的边缘翻页、正文插图、沉浸演出插图、角色页手动角色保留均完成设备实测。
- [ ] 在线生图成功出图未在本轮重新验证；NovelAI `500/502/504` 回退、Han 拒绝与参数降级由单测覆盖。
- [ ] 官方 NovelAI 端点与云端 TTS 最终播放未实测。
- [ ] 边缘翻页性能采样仅 17 帧，不能作为性能结论；完整测试套件未在本轮重跑。

### 本轮不做

- [ ] F 阶段听书页制作入口、制作页绑定进度、点句优先播成品与断点续做仍不在计划内。
- [ ] 不新增生图或 TTS 功能，只收尾点读默认行为、角色一致性和 1.22.2 发布。

### 发布产物

- [x] `dist/mozhi-1.22.2-vc118-debug.apk`（62,299,483 字节）
- [x] `dist/RELEASE_NOTES.md` 前插 1.22.2 段、`dist/TEST_REPORT.md` 前插本轮报告、1.22.2 截图与 `dist/SHA256SUMS.txt` 追加
- [x] Debug 签名，未配置 release 密钥；不可作为正式分发包。

## 35. 体验修复：点读释放、单角色选音色与工具栏配置（1.23.0）

日期：2026-12-06
版本：`1.23.0` / versionCode `119`；Room schema 保持 39。

### 已实现

- [x] 「点句朗读（总开关）」成为唯一点击接管开关；关闭后整章切句、点击解析与点击拦截全部停止。
- [x] 总开关关闭时，正文点击恢复翻页或呼出工具栏，左右边缘翻页不受影响；新安装默认开启总开关并保持只读对白，已有保存的关闭状态继续保留。
- [x] 角色编辑框新增「让 AI 帮我选音色」，只更新当前人物，不覆盖其他角色；返回后同步编辑框的引擎与音色。
- [x] 有章节与可靠文本锚点的新插图自动启用本书正文插图；纯书籍级图片与仅默认 `charOffset=0` 的图片不自动排入。
- [x] 选区工具栏全部操作均可配置到第一排或收进「更多」，并新增「恢复默认布局」。
- [x] 补充 `IllustrationRepositoryTest`，验证仓储插入后只在可靠锚点场景调用 `setArtEmbedded`。

### 验证边界

- [x] 4 套定向单测共 13 项通过，0 失败、0 错误、0 跳过：`TapReadingSettingsTest` 5、`SelectionToolbarItemsTest` 4、`IllustrationEmbeddingPolicyTest` 2、`IllustrationRepositoryTest` 2。
- [x] `assembleDebug` 通过；`emulator-5554` 覆盖安装成功，`versionName=1.23.0`、`versionCode=119`、`minSdk=26`、`targetSdk=37`。
- [x] 强制停止后冷启动正常，书架与既有阅读进度保留。
- [x] 设备实测：总开关关闭、对白过滤开启时，点击含对白正文只呼出阅读工具栏，没有朗读浮条；右侧边缘点击将进度从 56% 翻到 68%。
- [x] 设备实测：角色编辑框显示「让 AI 帮我选音色」；无可用云端音色时显示明确错误提示，不覆盖角色或卡死。
- [x] 设备实测：选区工具栏可将「复制」移出首排、将「解析」加入首排；恢复默认后回到划线、复制、词典、翻译、提问。
- [ ] 单角色 AI 选音色的成功分配结果未实测，当前设备没有可用云端音色。
- [ ] 本轮未生成新插图，自动排正文由仓储级测试覆盖；未重复做新图在阅读页与沉浸演出的端到端 UI 验证。
- [ ] 关闭点读后的开销优化未做帧率或 CPU 量化采样。
- [ ] 完整测试套件未在本轮重跑。

### 本轮不做

- [ ] F 阶段听书页制作入口、制作页绑定进度、点句优先播成品与断点续做仍不在计划内。
- [ ] 不新增生图或 TTS 功能，只收尾阅读交互与发布体验。

### 发布产物

- [x] `dist/mozhi-1.23.0-vc119-debug.apk`（62,316,395 字节）
- [x] `dist/RELEASE_NOTES.md` 前插 1.23.0 段、`dist/TEST_REPORT.md` 前插本轮报告、1.23.0 截图与 `dist/SHA256SUMS.txt` 追加
- [x] Debug 签名，未配置 release 密钥；不可作为正式分发包。

## 36. 读小说模式（章节整理、叠加层、按需出图与状态露出）（1.24.0）

日期：2026-12-06
版本：`1.24.0` / versionCode `120`；Room schema `39 → 40`（`chapter_stage_marks`、`stage_art_assets`）。

### 已实现

- [x] 移植 CicaTavern（AGPL-3.0）读小说模式工作流：不改原文，结构化标记落库 `chapter_stage_marks`，支持分页/滚动叠加层显示说话人/表情与地点/时间、章节 CG 嵌正文进图库、背景/立绘按书级图库缓存复用。
- [x] 补齐 `TabletReaderVisualTest` 9 个新参数，解除单元测试编译阻塞；修复 `NovelChapterText`、`NovelCastMarks` 与 `StageCompiler` 几处边界与来源标记问题。
- [x] `NovelStageRepository` 追踪 CG / 背景 / 立绘的实时状态（`未生成 / 生成中 / 已生成 / 失败 / 已关闭 / 本章未选`）与具体失败原因，并在 `NovelStageStatusCard` 中拆行直出，修复失败时误报「补图完成」的问题。
- [x] 补齐「批量整理章节」弹窗与 `startBatchMark` / `stopBatchMark` 范围调度（自动跳过已整理且未改动的章节，可选同步出背景与立绘）。
- [x] 章节整理与出图联动 `BookCharactersRepository` 与 `ImageConsistencyRepository` 已有角色档案、外貌定妆描述及 `castKeys` 参考配方；普通阅读页点句朗读优先采用「读小说模式」整理出的说话人。
- [x] 补齐 `THIRD_PARTY_NOTICES.md` 第 11 行与 `licenses/cicatavern-AGPL-3.0.txt` 许可声明。

### 验证边界

- [x] 13 套定向单测共 72 项通过，0 失败、0 错误、0 跳过。
- [x] `:app:assembleDebug` 通过；`app/schemas/com.mozhi.reader.core.database.MoReadDatabase/40.json` 已就位。
- [ ] Room `39 → 40` 覆盖安装迁移、真机 UI 交互与截图、真实外部文本整理与生图出图、点句真实云端音色播放均交由用户真机实测，未在本轮运行验证。
- [ ] 完整测试套件（含既有的 7 项无关失败单测）未在本轮重跑。

### 本轮不做

- [ ] F 阶段听书页制作入口、制作页绑定进度、点句优先播成品与断点续做仍不在计划内。
- [ ] 不修改既有 7 项无关失败单测。

### 发布产物

- [x] `dist/mozhi-1.24.0-vc120-debug.apk`（`62,576,151` 字节）
- [x] `docs/releases/v1.24.0.md`、`docs/releases/v1.24.0-test-report.md`、`dist/RELEASE_NOTES.md` 前插 1.24.0 段、`dist/TEST_REPORT.md` 前插本轮报告与 `dist/SHA256SUMS.txt` 追加
- [x] Debug 签名，未配置 release 密钥；不可作为正式分发包。


## 37. 阅读选区生图、小说标签避让与书架滑动切组（1.24.1）

日期：2026-12-06  
版本：`1.24.1` / versionCode `121`；Room schema 保持 `40`。

### 已实现

- [x] 修复生图 API 设置页键盘弹出后的可用高度：IME 与导航栏只扣减一次，参数表单保持滚动，固定保存栏留在键盘上方。
- [x] 小说模式说话人/表情、地点/时间标签只在正文行外的空白处绘制；页首或段落间隙不足时略过标签，地点行中点正确映射到行顶。原有叠加层开关逻辑已核实正常。
- [x] Studio 选区生图点「保留」时，把隐藏 annotations 预览和配方侧车文件提升为正式书籍插图，再保存带锚点的 Room 记录并返回阅读页；失败保留源预览便于重试。
- [x] 兼容显示先前版本已保留、仍在 `/annotations/` 下且有正文锚点的用户插图；未关联的生成中背景插图仍按原规则隐藏。
- [x] 书架列表和网格支持左右滑动切组，次序为全部、未分组、顶层分组及子组；搜索/多选时不触发切组。

### 验证边界

- [x] 12 套定向测试共 79 项通过，0 失败、0 错误、0 跳过。
- [x] `:app:assembleDebug` 通过；版本 `1.24.1` / `121`；Room schema 保持 `40`。
- [x] 覆盖安装到 `6e2aaa98` 并冷启动成功；启动截图存于 `dist/screenshots/launch-1.24.1.png`。
- [ ] 真实提供商生图与「正文长按 → 生图 → 保留 → 阅读正文显示」由用户在手机上做验收；本轮未触发外部生图 API。

### 发布产物

- [x] `dist/mozhi-1.24.1-vc121-debug.apk`（62,905,075 字节）与 SHA-256 已追加至 `dist/SHA256SUMS.txt`。
- [x] 发布说明、测试报告、启动截图与总览记录已更新。
- [x] Android Debug 签名，仅用于本地安装和验收。

## 38. 多渠道并发生图、逐槽位失败隔离与 1.25.0 收尾

日期：2026-12-07  
版本：`1.25.0` / versionCode `122`；Room schema 保持 `40`。

### 已实现

- [x] 工作台和插图批量队列支持 2 路或 3 路并发生成；单图任务仍使用当前方案，设置页可选择参与分发的已保存方案。
- [x] 新增兼容渠道解析：按模型族、人物数、参考图数、人物参考数、seed 能力和 Key 可用性筛选；同模型族中转站可并行，不兼容渠道跳过。
- [x] 每个槽位在请求前绑定渠道标识、显示名称、后端和 seed；失败槽重试复用原配方、原渠道与原 seed，不重新生成其他成功图片。
- [x] 单槽失败只影响当前槽位；部分成功保留候选，全部失败汇总报错。批量队列统计完成、失败、等待和运行状态，并支持只重试失败行。
- [x] 暂停队列后不再调度新行，已经发出的请求允许完成；批量重试不会覆盖既有成功记录。
- [x] 启用分发但没有兼容渠道时，工作台显示明确错误，队列当前行标记为 `failed`，两条路径均不发送请求且不静默回退到默认渠道。
- [x] 多风险渠道的计费确认按渠道聚合，每个渠道只显示一次；有效尺寸、步数和费用风险由统一设置逻辑派生。
- [x] 本轮新增文案均进入中英文资源，并通过本地化资源一致性和硬编码文本门禁。

### 验证边界

- [x] 13 套定向门禁共 87 项通过，`0` 失败、`0` 错误、`0` 跳过：`IllustrationQueueTest` 15、`ImageGenerationChannelResolverTest` 5、`HardcodedTextRatchetTest` 2、`LocalizationResourceParityTest` 2、`IllustrationEmbeddingEndToEndTest` 2、`ImageApiSettingsStoreTest` 12、`PortraitCutoutTest` 8、`SpriteCutoutCacheTest` 4、`ShelfGroupNavigationTest` 3、`TabletBookshelfVisualTest` 10、`ImageStudioGenerationStateTest` 12、`EmbeddedArtLayoutTest` 8、`NovelOverlayRenderingTest` 4。
- [x] 完整回归共 `2828` 项，`2802` 通过、`8` 失败、`18` 跳过；8 项均为既有基线失败，与本轮多渠道改动无关。
- [x] `:app:assembleDebug` 成功；APK v2 签名有效，证书为 `CN=Android Debug`；版本 `1.25.0` / `122`，`minSdk=26`、`targetSdk=37`。
- [x] 同一 APK 已在 `KeyNest_API35` 模拟器覆盖安装成功，冷启动 `MainActivity` 正常、进程保持前台、崩溃日志为空，首屏截图已保存。`adb devices -l` 仍无真实手机，因此 USB 真机安装和真机观感未验证。
- [ ] 未调用真实生图 API；真实供应商并发、限流、成图、网络错误恢复和实际扣费均未验证。

### 发布产物

- [x] `dist/mozhi-1.25.0-vc122-debug.apk`，`66,013,505` 字节，SHA-256 `809CE2F2F47875793CBC1DFFA2C54DD8810E22DAA5494249E1ADD4013670B446`。
- [x] 发布说明、测试报告、交接快照和校验文件已更新。
- [x] Android Debug 签名，仅用于本地安装和体验验证。
