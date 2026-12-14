> 2026-12-14 Git 状态：1.29.0 源码已提交至 `b41ca40`，其中功能主线包含 `244b164`，后续有治理拆分 `96bc91e`、恢复/文案修复 `c3b794e` 与交接提交 `b41ca40`；尚未推送。当前文档同步和一条测试本地化断言仍为未提交工作树改动。下方较早条目中的“源码未提交”均指当时状态。

## 1.29.0 生图与正文插图痛点修复（2026-12-14）

- 完成独立 `IMAGE_PROMPT` 用途及 `IMAGE_PROMPT → CHEAP → CHAT` 回退；任务详情展示原文、规划、正向、负向和人物提示词预算；规划失败显示恢复卡片并阻止付费生图，批量任务标为 `failed`；主/负/人物提示词超限在发网前失败。既有抠图保脸、中英提示词分离、方案/预设入口拆分、生成面板分区、调整返回、改写防误触、正文插图编辑/移除及后台任务恢复继续保留。
- 最终全量 `:app:testDebugUnitTest :app:assemblePerformance -PmoreadTestForks=4 --max-workers=4 --continue --console=plain` 成功（4m49s）：587套3257项，3239通过、18跳过、0失败/错误。治理检查1580源码文件及diff门禁通过。单 JVM 长套件曾触发 Robolectric 原生位图回收崩溃；默认4 fork全量通过，后续不以单 JVM 长套件作为唯一门禁。
- Performance APK：`dist/verification/1.29.0/image-pipeline-final-20261214/image-pipeline-performance-20261214.apk`，30,559,923字节，SHA-256 `8A3B2165B66386203E5D7E4A10513F2351A0039A58845FF2779D88DC5F111688`，APK v2 Android Debug签名通过。已上传 `performance-latest`，重新下载远端资产后核对大小和 SHA-256 与本地一致；未安装设备，未调用收费/NSFW生图服务。
- [验收报告](releases/v1.29.0-image-generation-painpoints.md) · [改进计划](plans/v1.30-image-pipeline-upgrade.md) · [最终全量摘要](../dist/verification/1.29.0/image-pipeline-final-20261214/summary.json)。

## 1.29.0 演出模式角色资料入口（2026-12-13）

- 演出名牌轻点推进、长按打开角色资料底部弹层；资料、当前章节外貌和有声书音色复用现有档案。未知/歧义称呼先关联或新建，稳定 identity 绑定朗读角色。雨夜背景、说话人/小像样式、原版演出设置保持不变。Room 43→44 只新增可空绑定键与唯一索引，旧音频保留。实际 Compose 截图及兼容边界见[验收报告](releases/v1.29.0-stage-mode-polish.md)。
- 全量 `:app:testDebugUnitTest :app:assembleDebug :app:assembleRelease -PmoreadTestForks=1 --max-workers=2 --continue --console=plain` 成功（7m08s）：580套3228项，3210通过、18跳过、0失败/错误。治理1567源码文件、diff检查通过。
- Debug APK：`dist/verification/1.29.0/stage-character-final-debug-20261213.apk`，67,843,886字节，SHA-256 `741B5C42F932E971D9278902510B44D1598FE9984C061CBE9CEA6C973F671795`，APK v2 Android Debug签名通过；已上传GitHub Debug预发布。未安装/操作设备，未调用真实服务。功能源码已提交为 `3486ee1`，尚未推送。

## 1.29.0 八项体验改造（2026-12-13）

- 书架紧凑筛选与真实跟手分页、52dp 选区条、阅读深浅浮层、自定义底栏、居中生图模式菜单、内置预设编辑/删除/恢复及工作台 2×2 首页完成。八项实际 Compose 渲染、数据兼容和边界见[验收报告](releases/v1.29.0-painpoints-redesign.md)。
- 最终 `:app:testDebugUnitTest :app:assembleDebug :app:assembleRelease -PmoreadTestForks=1 --max-workers=2 --continue --console=plain` 成功（3m34s）：578套3213项，3195通过、18跳过、0失败/错误。首轮菜单测试文字定位歧义已修正后全量重跑。治理1561文件、diff检查通过。
- Debug APK：`dist/verification/1.29.0/painpoints-redesign-debug-20261213.apk`，67,824,074字节，SHA-256 `159C7134B3CD353929D765371F8987ED3E77D4F303404BD4367934B7EA98C6C4`，Android Debug v2签名通过；Release未签名。已上传[Debug预发布](https://github.com/wxz1844113521-lab/MoRead/releases/tag/debug-latest)，远端大小和digest一致。未安装/操作设备，未调用真实收费服务；源码未提交。

## 1.29.0 立绘与整理操作改进（2026-12-12）

- 立绘库显示当前角色原地任务进度；生成清单改为紧凑共用底部弹层，提示词和高级参数默认折叠；整理候选可在采用前查看对白/角色/场景/变更；高级工具子页返回来源页签。旧任务、候选、图片及配置保持兼容。使用与实际界面见[验收报告](releases/v1.29.0-workbench-flow-polish.md)。
- 定向7套34项通过；补充窄屏及英文短窗口后，最终 `:app:testDebugUnitTest :app:assembleDebug :app:assembleRelease -PmoreadTestForks=1 --max-workers=2 --continue --console=plain` 成功（6m54s）：572套3188项，3170通过、18跳过、0失败/错误。首轮全量发现绕过共用弹层，已修复并全量重跑。治理1551文件与diff门禁通过。
- Debug APK：`dist/verification/1.29.0/workbench-flow-debug-20261212.apk`，69,482,286字节，SHA-256 `D987FC49717446BD50EA40A82BAC89249C9CC3AD64EAA9863A4199325A8BC3E0`，APK v2 Android Debug签名通过；Release未签名。ADB可见设备，但未安装/操作设备，未调用真实生图服务。

## 1.29.0 多页面进入卡顿优化（2026-12-12）

- 工作台按角色、插图和用途预建索引并在后台准备展示数据；任务摘要只读活动批次及当前详情批次，历史仍分页读取；本地 TTS 音色改为打开选择器时加载。正文和舞台首屏按当前章及邻章读取插图，跳远章按需补读；正文邻页位图拆开延迟准备。视觉小说复用有容量限制的立绘缓存，合并并发解码；字体和封面文件检查移到后台。
- 定向8套59项通过；最终 `:app:testDebugUnitTest :app:assembleDebug :app:assembleRelease -PmoreadTestForks=1 --max-workers=2 --continue --console=plain` 成功（6m41s）：571套3181项，3163通过、18跳过、0失败/错误。治理（1547文件）与 diff 门禁通过。
- Debug APK：`dist/verification/1.29.0/navigation-performance-debug-20261212.apk`，69,481,370字节；SHA-256 `3EF7B9F1F58D403F142E952092DAA009564806C6A4395B443951EBA1810D1BD6`；Android Debug APK v2签名通过，Release未签名。
- ADB无连接设备，未测实体手机帧耗时，不能以自动化功能回归代替真机流畅度验收。未调用真实生图/对话API。完整说明见[多页面进入优化](releases/v1.29.0-navigation-performance.md)。

## 1.29.0 生图服务页面改版（2026-12-12）

- 按确认稿替换旧生图设置布局：服务商、模型与密钥使用当前页底部弹层；省钱锁直接切换、图生图能力只读；高级参数和存储画质进入独立子页。移除旧三页签/分流普通入口，保留旧数据、旧任务和路由兼容。实际 Compose 截图与交互见[验收报告](releases/v1.29.0-image-service-settings.md)。
- 最终 `:app:testDebugUnitTest :app:assembleDebug :app:assembleRelease -PmoreadTestForks=1 --max-workers=2 --continue --console=plain`：569套3175项，3157通过、18跳过、0失败/错误，BUILD SUCCESSFUL（8m9s）。治理（构建时1543、收尾1544文件）和diff门禁通过；并行任务后续改动不代表已进入本次APK和测试。
- Debug APK：`dist/verification/1.29.0/image-service-ui-debug-20261212.apk`，69,481,370字节；SHA-256 `F9296BC037BCD266CE29F0EB1974A41A0EDB25515309B8E0670795C8F54EA3CA`，APK v2 Android Debug签名通过；Release未签名。未安装设备，未调用真实生图服务。
- [全量计数](../dist/verification/1.29.0/image-service-full-summary-20261212.json) · [完整日志](../dist/verification/1.29.0/image-service-full-final-20261212.log)。
- 已上传到[个人fork的Debug预发布](https://github.com/wxz1844113521-lab/MoRead/releases/tag/debug-latest)，远端APK大小和SHA-256 digest与本地一致；未提交源码。固定Debug链接会随后续包更新。

## 1.29.0 提示词整理 401 诊断与详情页首帧卡顿修复（2026-12-12）

- 任务生成失败定位在“提示词整理”的对话模型请求，不是生图 Key：401/403 错误现在保留实际 HTTP 状态码，并显示对话服务与模型；仅在认证被拒时回退到另一个已显式分配的对话模型，超时/429 等不会跨服务重复提交。详情页封面元数据检查与解码移出主线程，移除全屏重复模糊，缺失封面改为异步 fallback。
- AI 与详情页定向回归通过；完整 `:app:testDebugUnitTest -PmoreadTestForks=1 --max-workers=2`：568 套 3162 项，18 项可选材料跳过，0 失败/错误。`:app:assembleDebug` 成功；`py -3 scripts/check_governance.py`（1534 文件）与 `git -c core.safecrlf=false diff --check` 通过。
- Debug APK：`app/build/outputs/apk/debug/app-debug.apk`，67,898,367 字节，SHA-256 `C253868B2CD69F6BD1BFA5945646921DE133E48B84F72253816B6B14687B7EBA`。未连接设备，未调用真实生图/对话服务。

## 1.29.0 小说生图工作流最终集成（2026-12-12）

- 完成方案层级与分类模型、旧配置恢复、正文选区/方案、统一任务详情/请求追踪及改图入口；固定样例覆盖当前服装与姿态、炼丹场景隔离、九/六/五枚数量、移除 photo (medium) 后不回流。详细边界见[最终验收报告](releases/v1.29.0-image-workflow-and-presets.md)。
- 最终 `:app:testDebugUnitTest :app:assembleDebug :app:assembleRelease -PmoreadTestForks=1 --max-workers=2 --continue --console=plain`：565 套、3150 项，3132 通过、18 跳过、0 失败/错误；Debug/Release 均构建成功，耗时5m28s。`py -3 scripts/check_governance.py` 与 `git -c core.safecrlf=false diff --check` 通过。
- Debug APK：`dist/verification/1.29.0/image-workflow-contract-debug-20261212.apk`，67,898,367字节，SHA-256 `7466B83154678F58487BCF8599A7AD012ECB93C5C835C641EFB6CEDC1D3B6271`，APK v2 Android Debug签名通过；Release产物未签名。未连接/安装设备，未调用真实生图服务。
- [全量计数](../dist/verification/1.29.0/image-workflow-contract-full-summary-20261212.json) · [完整日志](../dist/verification/1.29.0/image-workflow-contract-final-20261212.log) · [565套JUnit XML](../dist/verification/1.29.0/image-workflow-final-junit-20261212/)。

## 1.29.0 小说生图工作流与统一预设（2026-12-11）

- 全局入口分为生图、生图预设、高级工具；背景/立绘/CG 独立默认模型，正文当前方案就地弹窗，临时选择可取消且默认保留手写提示词。旧画风模板和高级规则数据沿用，配置包明确不含 API 配置/凭据与原图；选文编辑紧凑化，移除多余 NSFW 说明 UI。
- 定向9套62项通过，补充视觉定向31项通过；最终完整`:app:testDebugUnitTest :app:assembleRelease :app:assembleDebug -PmoreadTestForks=1 --max-workers=2 --console=plain`成功（3m38s）：562套3135项，3117通过、18跳过、0失败/错误。治理及diff门禁通过。
- Debug APK：`dist/verification/1.29.0/image-workflow-presets-debug-20261211.apk`，67,476,015字节，SHA-256 `AB117A92DC718864C3F5D8BDE7588B97E8CEBC6EC80668D40882D8C6EA056B06`，APK v2 Android Debug签名通过；Release未签名。未安装设备、未调用真实生图服务。
- [功能与兼容报告](releases/v1.29.0-image-workflow-and-presets.md) · [全量计数](../dist/verification/1.29.0/image-workflow-full-summary-20261211.json) · [日志](../dist/verification/1.29.0/image-workflow-full-final-20261211.log)。

## 1.29.0 图片修改与正文选区生图（2026-12-11）

- 正文段落支持不连续多选与重复点击取消，同章跨页保留而不包含中间未选段落；翻页/滚动仍可继续。所有生图入口复用横向阶段摘要和独立详情，按真实任务记录展示批量完成数、阶段耗时与错误历史，不新增自动重试。原有放大、AI提示词修改、图生图与NovelAI手动免重复费用确认保持覆盖。
- 定向9套81项通过；临时旧算法红测11项中7项真实断言失败，确认离散选择修复有效。最终完整单测559套3124项：3106通过、18项可选本地材料跳过、0失败/错误。Debug/Release构建成功；治理及diff门禁通过。
- Debug APK：`dist/verification/1.29.0/image-selection-progress-debug-20261211.apk`，69,008,210字节，SHA-256 `EB2F8304265014695BF469A7C183709CCCACF257257BF04264420FAD11141DA7`，APK v2 Android Debug签名通过。Release APK未签名。未连接设备、未安装最终包、未调用真实生图服务。
- [功能、边界与验收记录](releases/v1.29.0-image-revision-and-selection.md) · [全量测试计数](../dist/verification/1.29.0/image-selection-progress-full-summary-20261211.json) · [完整测试日志](../dist/verification/1.29.0/image-selection-full-tests-20261211.log)。

## 1.29.0 生图模型目录拉取修订（2026-12-10）

- 拉取/重试提交 Base URL 草稿；等待写入前绑定请求意图，关闭、切换方案/服务商及改 Key 时令旧意图失效。目录请求取消时中断 OkHttp I/O 并关闭响应；错误支持中英界面。
- 新功能10套33项通过；完整`:app:testDebugUnitTest :app:assembleRelease :app:assembleDebug -PmoreadTestForks=1 --max-workers=2`成功：543套3057项，3057中有18个可选材料跳过，0失败/错误。静态门禁通过；独立只读审查PASS。
- 当前最新 Debug APK：`dist/verification/1.29.0/image-model-fetch-final-debug-20261210.apk`，68,637,026字节，SHA-256 `A638899D5C4A88C0B03970FAA9031CAEC05E3E722252FA21C7521C1CEA53F34A`，Android Debug APK v2签名通过。未连接设备、未调用真实生图服务。
- [验收报告](releases/v1.29.0-image-model-fetch.md)；[完整测试计数](../dist/verification/1.29.0/image-model-fetch-full-test-summary-20261210.json)。

## 1.29.0 生图方案弹窗与主页分组动画（2026-12-10）

- 方案选择改为紧凑弹窗；主页分组栏滑动时临时显示，结束约1.4秒后淡出，书架内容按方向过渡。
- 5套19项定向回归通过；另跑分组栏延时收起测试2项通过（与前一轮有1项重叠），治理门禁通过。
- 当前 APK：`dist/verification/1.29.0/image-list-and-shelf-transient-groups-debug-20261210.apk`，68,625,510字节，SHA-256 `50B119494A20E8F477320315889CD91A4ACC1579F9611A67464A3402F3391FFA`。Debug APK v2签名通过；本轮未连接设备。
- [完整交互与验证记录](releases/v1.29.0-image-list-and-shelf-transitions.md)。

## 1.29.0 多渠道生图续修（2026-12-08）

- 当前源码定向16套199项通过，0失败、0错误、0跳过；同轮`:app:assembleDebug`成功（1m3s）。本条为本轮定向结果，不沿用下方历史全量数。
- 经真实工作台提交、请求快照、客户端HTTP和PNG保存路径验证三路重叠执行；按用途独立轮转、后台费用边界、队列原渠道与配置指纹绑定、SFW限制和虾蹬尺寸协议均有回归。测试HTTP由进程内拦截器隔离。
- 最终日志`dist/verification/1.29.0/routing-final-tests-and-apk-20261208.log`，JUnit计数`routing-final-test-summary-20261208.json`及`routing-final-junit/`。使用`M:`工作树、JDK21和`-g C:\Users\ze233\.gradle`，`--tests`紧跟`:app:testDebugUnitTest`，随后才指定`:app:assembleDebug`；并行fork为2。
- 当前交付`dist/verification/1.29.0/image-routing-final-debug-20261208.apk`，67,118,599字节，SHA-256 `30ABF11072B9548D87DC4514B5FC87050A0D6EDF9D578A90AF74CAE499BB4E6C`；1.29.0/vc126/Room43，APK v2 Android Debug签名通过。
- API35 x86_64模拟器覆盖安装、冷启动和安装APK哈希核对通过，当前进程未见崩溃。ADB无实体手机；本轮未做手机触控验收。
- 线上安全题材最终同批冒烟：虾蹬200且图片可解码；AI生图200且图片可解码，但请求横图实际返回1024×1024；签到公益站最新轮及复查403。三个渠道均仅SFW，未发NSFW，密钥不写入报告。
- [完整修复与验证](releases/v1.29.0-image-routing-verification.md)。


## 1.29.0 单章管理与图片体验（2026-12-07）

- 版本1.29.0/vc126/Room43；定向13套92项通过，全量516套2901项：2883通过、0失败/错误、18可选材料跳过，Debug构建成功（4m2s）。
- `dist/mozhi-1.29.0-vc126-debug.apk`，66,976,396字节，SHA-256 `BE82F16F9211ACC1D52793C0EA58D8FDF3A578600866C13F2D6E8D324D28BB86`；APK v2 Android Debug签名通过。
- 最终包已安装离线模拟器并启动进入单章详情；用户要求“先不要测试了”后停止后续测试与设备操作，剩余设备体验不作通过结论。
- [发布](releases/v1.29.0.md) · [既有验证](releases/v1.29.0-test-report.md) · [迁移](releases/v1.29.0-migration.md)。未操作实体手机或调用真实收费服务。

## 1.28.0-vc125 最新验收（2026-12-07）

- Room保持42，无新增迁移。完成工作台四个独立页面、角色立绘库、多图切换与任务四格分区。
- 包装脚本执行完整`:app:testDebugUnitTest :app:assembleDebug -PmoreadTestForks=1 --no-configuration-cache --continue`，4m58s成功。
- 最终513套2884项：2866通过，0失败/0错误，18项可选材料跳过；定向46项全部通过。
- APK：`dist/mozhi-1.28.0-vc125-debug.apk`，63,741,663字节，v2 Android Debug签名通过。
- SHA-256：`2F879089638A1D442BF8EA291FC09590A3890238895F5EEB0A29007C8F71D787`。
- API35离线模拟器从1.27.0升级，旧数据/双进度、四页导航、角色库切换/旧图保留/重启恢复均通过；未操作实体手机或调用收费API。
- [发布说明](releases/v1.28.0.md) · [测试报告](releases/v1.28.0-test-report.md) · [截图](../dist/screenshots/1.28.0/README.md)。

---

## 1.27.0-vc124 最新验收（2026-12-07）

- Room42，集中41→42迁移；`scripts/gradle.ps1`环境与下文相同。
- 最终执行 `:app:testDebugUnitTest :app:assembleDebug -PmoreadTestForks=1 --no-configuration-cache --continue --console=plain` 成功。
- 513套2874项：2856通过，0失败/0错误，18项可选本地材料测试跳过。
- 交付 `dist/mozhi-1.27.0-vc124-debug.apk`，签名为Android Debug；精确大小与SHA-256见[发布说明](releases/v1.27.0.md)。
- API35模拟器已从1.26.0保留数据升级、冷启动并完成导航与VN进度验收；真实手机和真实收费API未验证。
- [测试/迁移报告](releases/v1.27.0-test-report.md)，[完整结果与日志](../dist/verification/1.27.0/junit-report/index.html)，[流程截图](../dist/screenshots/1.27.0/README.md)。

## 环境

| 项 | 值 |
| --- | --- |
| JDK | `C:\Users\ze233\.gradle\jdks\jetbrains_s_r_o_-21-amd64-windows.2`（21） |
| Android SDK | `D:\Android\Sdk` |
| 需要组件 | `platforms;android-37.0`、`build-tools;37.0.0` |
| Gradle | 9.6.1（wrapper 自带） |
| 模拟器 | `emulator-5554`，API 35，1080x2400 |
| Gradle 缓存 | `GRADLE_USER_HOME=C:\gradle-home`（避免中文路径与默认缓存冲突） |
| 网络代理 | 模拟器内访问宿主机代理用 `10.0.2.2:7890` |

## 命令

```powershell
$env:JAVA_HOME='C:\Users\ze233\.gradle\jdks\jetbrains_s_r_o_-21-amd64-windows.2'
$env:ANDROID_HOME='D:\Android\Sdk'
$env:ANDROID_SDK_ROOT='D:\Android\Sdk'
$env:GRADLE_USER_HOME='C:\gradle-home'
cd 'D:\1_ze zhuan yong\日用软件开发\MoRead'
.\scripts\gradle.ps1 assembleDebug
```

仓库路径含中文，直接 `gradlew.bat` 可能触发 classpath 编码问题；`scripts/gradle.ps1` 会临时映射盘符并在结束后清理。

## 基线结果

- `assembleDebug` 成功，首次构建 12 分 4 秒（含 Gradle 发行版下载）。
- 产物：`app/build/outputs/apk/debug/app-debug.apk`（约 56 MB）。
- `adb install -r` 成功，`com.mozhi.reader/.MainActivity` 可正常启动。

## 1.8.0 生图工作台验证

```powershell
$env:JAVA_HOME='C:\Users\ze233\.gradle\jdks\jetbrains_s_r_o_-21-amd64-windows.2'
$env:ANDROID_HOME='D:\Android\Sdk'
$env:ANDROID_SDK_ROOT='D:\Android\Sdk'
$env:GRADLE_USER_HOME='C:\gradle-home'
.\scripts\gradle.ps1 :app:testDebugUnitTest --tests "com.mozhi.reader.feature.illustration.StudioWorkbenchTest" --tests "com.mozhi.reader.feature.illustration.ImageStudioVisualTest" --tests "com.mozhi.reader.feature.illustration.IllustrationQueueTest" --tests "com.mozhi.reader.ui.HardcodedTextRatchetTest" --no-configuration-cache
.\scripts\gradle.ps1 :app:testDebugUnitTest -PmoreadTestForks=1 --no-configuration-cache
.\scripts\gradle.ps1 :app:assembleDebug --no-configuration-cache
```

- 工作台定向测试通过。
- 单分叉全量单元测试通过：470 个测试套件、2590 项测试、0 失败、0 错误、18 跳过。
- 默认四分叉全量运行曾出现一次 `BookDetailLoadingTest` 的 `Dispatchers.Main` 跨测试隔离异常；该测试单独复跑通过，单分叉全量运行也通过。该问题与生图工作台无关，未在本轮修改无关测试框架。
- Debug APK：`app/build/outputs/apk/debug/app-debug.apk`，版本 `1.8.0`（versionCode 92）。
- 模拟器 `emulator-5554` 安装并冷启动成功；作品页五个页签可实际切换。
- 当前样书没有历史插图，因此作品详情与清理在 Compose 测试中使用固定数据验证；没有调用真实生图 API。

## 1.11.0 演出对白点读验证

```powershell
$env:JAVA_HOME='C:\Users\ze233\.gradle\jdks\jetbrains_s_r_o_-21-amd64-windows.2'
$env:ANDROID_HOME='D:\Android\Sdk'
$env:ANDROID_SDK_ROOT='D:\Android\Sdk'
$env:GRADLE_USER_HOME='C:\gradle-home'
.\scripts\gradle.ps1 :app:testDebugUnitTest --tests '*HardcodedTextRatchetTest*' --tests 'com.mozhi.reader.core.media.*' --tests '*Stage*' -PmoreadTestForks=1 --no-configuration-cache
.\scripts\gradle.ps1 :app:assembleDebug --no-configuration-cache
```

- 定向测试通过：156 项，0 失败，0 错误，8 跳过。
- Debug APK：`app/build/outputs/apk/debug/app-debug.apk`，版本 `1.11.0`（versionCode 100），61,961,619 字节。
- 产物：`dist/mozhi-1.11.0-vc100-debug.apk`，SHA-256 见 `dist/SHA256SUMS.txt`。
- 模拟器 `emulator-5554` 覆盖安装成功，Room schema 保持 38，书架与阅读进度未丢。
- 实测：详情页「沉浸演出」入口、对白气泡波纹按钮、朗读与停止、声景页「对白朗读键」开关。

## 1.18.1 NovelAI 生图可靠性验证

```powershell
$env:JAVA_HOME='C:\Users\ze233\.gradle\jdks\jetbrains_s_r_o_-21-amd64-windows.2'
$env:ANDROID_HOME='D:\Android\Sdk'
$env:ANDROID_SDK_ROOT='D:\Android\Sdk'
$env:GRADLE_USER_HOME='C:\gradle-home'
.\scripts\gradle.ps1 :app:testDebugUnitTest `
  --tests '*NovelAiImageClientTest*' `
  --tests '*ImagePromptComposerTest*' `
  --tests '*ImagePromptDialectTest*' `
  --tests '*ImageReferenceCacheTest*' `
  --tests '*ImageConsistencyStorageTest*' `
  --tests '*AiErrorTest*' `
  --tests '*LocalizationResourceParityTest*' `
  --tests '*HardcodedTextRatchetTest*' `
  --no-configuration-cache
.\scripts\gradle.ps1 :app:assembleDebug --no-configuration-cache
```

- 定向测试共 35 项，0 失败、0 错误、0 跳过；硬编码文案棘轮在未设置更新变量时通过。
- Debug APK：`app/build/outputs/apk/debug/app-debug.apk`，版本 `1.18.1`（versionCode 109），62,245,519 字节。
- 产物：`dist/mozhi-1.18.1-vc109-debug.apk`，SHA-256 见 `dist/SHA256SUMS.txt`。
- `emulator-5554` 覆盖安装与冷启动通过；`versionName=1.18.1`、`versionCode=109`，书架正常渲染。
- `apksigner` 验证签名为 `CN=Android Debug`；本包不能作为正式 release 包。

## 1.18.2 NovelAI 生图可靠性收尾验证

```powershell
$env:JAVA_HOME='C:\Users\ze233\.gradle\jdks\jetbrains_s_r_o_-21-amd64-windows.2'
$env:ANDROID_HOME='D:\Android\Sdk'
$env:ANDROID_SDK_ROOT='D:\Android\Sdk'
$env:GRADLE_USER_HOME='C:\gradle-home'
.\scripts\gradle.ps1 :app:testDebugUnitTest `
  --tests '*NovelAiImageClientTest*' `
  --tests '*ImagePromptComposerTest*' `
  --tests '*ImagePromptDialectTest*' `
  --tests '*ImageReferenceCacheTest*' `
  --tests '*ImageConsistencyStorageTest*' `
  --tests '*AiErrorTest*' `
  --tests '*LocalizationResourceParityTest*' `
  --tests '*HardcodedTextRatchetTest*' `
  --no-configuration-cache
.\scripts\gradle.ps1 :app:assembleDebug
```

- 定向测试共 41 项，0 失败、0 错误、0 跳过。
- Debug APK：`app/build/outputs/apk/debug/app-debug.apk`，版本 `1.18.2`（versionCode 110），62,245,519 字节。
- 产物：`dist/mozhi-1.18.2-vc110-debug.apk`，SHA-256 为 `59546c000f6048cdc390137220edf5ec27dc4af017842386d3552fb1464b667d`。
- `emulator-5554` 覆盖安装与冷启动通过；`versionName=1.18.2`、`versionCode=110`，书架正常渲染。
- 应用内真实中转测试生成成功：`nai-diffusion-4-5-full`；中文提示词在未配置对话模型时显示配置引导。
- `apksigner` 验证签名为 `CN=Android Debug`；本包不能作为正式 release 包。

## 1.19.0 阅读体验五项联动验证

```powershell
$env:JAVA_HOME='C:\Users\ze233\.gradle\jdks\jetbrains_s_r_o_-21-amd64-windows.2'
$env:ANDROID_HOME='D:\Android\Sdk'
$env:ANDROID_SDK_ROOT='D:\Android\Sdk'
$env:GRADLE_USER_HOME='C:\gradle-home'
.\scripts\gradle.ps1 :app:testDebugUnitTest `
  --tests "com.mozhi.reader.core.datastore.SelectionToolbarItemsTest" `
  --tests "com.mozhi.reader.core.speech.TapSentenceResolverTest" `
  --tests "com.mozhi.reader.feature.reader.EmbeddedArtAdmissionTest" `
  --tests "com.mozhi.reader.feature.reader.ReaderKnowledgeViewModelTest" `
  --no-configuration-cache
.\scripts\gradle.ps1 :app:assembleDebug
```

- 定向测试共 17 项，0 失败、0 错误、0 跳过。
- Debug APK：`app/build/outputs/apk/debug/app-debug.apk`，版本 `1.19.0`（versionCode 111），62,263,855 字节。
- 产物：`dist/mozhi-1.19.0-vc111-debug.apk`，SHA-256 见 `dist/SHA256SUMS.txt`。
- `emulator-5554` 覆盖安装与冷启动通过；`versionName=1.19.0`、`versionCode=111`，`minSdk=26`、`targetSdk=37`。
- 设备实测：选区工具栏关闭「复制」后从首排消失，覆盖安装后设置保留。
- 设备实测：只开「只读角色对白」时点旁白不触发；两个点句开关都打开后点对白出现「正在合成语音…」浮条、说话人、换音色与取消。
- 设备实测：人物资料同步显示「已同步 1 位人物到角色音色」；人物卡「绑定音色」进入角色编辑并定位该人物。
- 未做 UI 实测：新插图即时排入正文（由 `EmbeddedArtAdmissionTest` 覆盖）、演出模式新图即时刷新、最终音频内容试听。
- `apksigner` 验证签名为 `CN=Android Debug`；本包不能作为正式 release 包。

## 已知告警（不影响构建）

- Kotlin 弃用与冗余调用告警约 100 条，集中在 Compose 图标、`LocalClipboardManager`、EPUB v9 兼容模型。
- `stripDebugDebugSymbols` 提示 4 个 so 无法裁剪，按原样打包。
- Hilt 注解处理提示未识别选项，属 AGP/Hilt 版本组合告警。
- ObjectBox 生成器输出 AGPLv3 版权声明，属依赖自身信息。

## 注意事项

- `compileSdk` / `targetSdk` 为 37，`minSdk` 26；升级 SDK 时同步补 `build-tools`。
- 模拟器未预装 MoRead，需先 `adb install`。

## 常用操作

```powershell
# 安装到模拟器
& 'D:\Android\Sdk\platform-tools\adb.exe' install -r app\build\outputs\apk\debug\app-debug.apk

# 重启 App
& 'D:\Android\Sdk\platform-tools\adb.exe' shell am force-stop com.mozhi.reader
& 'D:\Android\Sdk\platform-tools\adb.exe' shell am start -n com.mozhi.reader/.MainActivity

# 截图（先落到 C:\tmp，中文路径 adb pull 会失败）
& 'D:\Android\Sdk\platform-tools\adb.exe' shell screencap -p /sdcard/s.png
& 'D:\Android\Sdk\platform-tools\adb.exe' pull /sdcard/s.png C:\tmp\moread_shots\s.png
```

单元测试（语音模块）：

```powershell
.\scripts\gradle.ps1 :app:testDebugUnitTest --tests "com.mozhi.reader.core.speech.*" -PmoreadTestForks=1 --no-configuration-cache
```

## 1.20.0 生图与 TTS 稳定性验证

```powershell
$env:JAVA_HOME='C:\Users\ze233\.gradle\jdks\jetbrains_s_r_o_-21-amd64-windows.2'
$env:ANDROID_HOME='D:\Android\Sdk'
$env:ANDROID_SDK_ROOT='D:\Android\Sdk'
$env:GRADLE_USER_HOME='C:\gradle-home'
.\scripts\gradle.ps1 :app:testDebugUnitTest `
  --tests "com.mozhi.reader.ai.client.AiErrorTest" `
  --tests "com.mozhi.reader.ai.client.ImagePromptSanitizerTest" `
  --tests "com.mozhi.reader.ai.client.MimoFishTtsClientTest" `
  --tests "com.mozhi.reader.ai.client.NovelAiImageClientTest" `
  --tests "com.mozhi.reader.ai.client.TtsHttpTransportTest" `
  --tests "com.mozhi.reader.ai.media.ImagePromptComposerTest" `
  --no-configuration-cache
.\scripts\gradle.ps1 :app:assembleDebug
```

- 定向测试共 43 项，0 失败、0 错误、0 跳过。
- Debug APK：`app/build/outputs/apk/debug/app-debug.apk`，版本 `1.20.0`（versionCode 113），62,282,895 字节。
- SHA-256：`A2C3079D05B801026734AF9899E92743CC5482188FCC797DBE80D86B56802F76`。
- `emulator-5554` 覆盖安装通过；`versionName=1.20.0`、`versionCode=113`、`minSdk=26`、`targetSdk=37`。
- 应用内真实中转测试生成成功：`https://api.cunzaijiang.cn`、`nai-diffusion-4-5-full`，页面显示生成图。
- 当前测试网络无法连通 Fish Audio；云端 TTS 播放未成功实测，失败会在有限时间内结束并显示错误。
- `apksigner` 验证签名为 `CN=Android Debug`，证书 SHA-256 为 `7e6eb45814d9e6efc14f5696415aaf9b2fbdb733d24a9973c86836f48b14e498`；本包不能作为正式 release 包。

## 1.21.0 生图回退与书架冷启动验证

```powershell
$env:JAVA_HOME='C:\Users\ze233\.gradle\jdks\jetbrains_s_r_o_-21-amd64-windows.2'
$env:ANDROID_HOME='D:\Android\Sdk'
$env:ANDROID_SDK_ROOT='D:\Android\Sdk'
$env:GRADLE_USER_HOME='C:\gradle-home'
.\scripts\gradle.ps1 :app:testDebugUnitTest `
  --tests "com.mozhi.reader.ai.client.AiErrorTest" `
  --tests "com.mozhi.reader.ai.client.ImagePromptSanitizerTest" `
  --tests "com.mozhi.reader.ai.client.NovelAiImageClientTest" `
  --tests "com.mozhi.reader.ai.media.ImagePromptComposerTest" `
  --no-configuration-cache
.\scripts\gradle.ps1 :app:assembleDebug
```

- 定向测试共 38 项，0 失败、0 错误、0 跳过。
- Debug APK：`app/build/outputs/apk/debug/app-debug.apk`，版本 `1.21.0`（versionCode 114），62,282,951 字节。
- SHA-256：`9EAA85AEDB98BB87CC3459BA36CE025C3A66EE250A6C6C4AE3965D127727D869`。
- `emulator-5554` 覆盖安装通过；`versionName=1.21.0`、`versionCode=114`、`minSdk=26`、`targetSdk=37`。
- 书架冷启动加载态验证通过；应用内真实测试生成实际返回 `401 API Key 无效或没有权限`，在线成功出图未完成验证。
- NovelAI `500/502/504` 精简回退与 Han / 中文提示词防护由定向单测覆盖；官方端点与真实持续 `500` 未实测。
- 本包为 `CN=Android Debug` 签名，不能作为正式 release 包。

## 1.24.1 选区生图入正文、阅读标签避让和书架滑动分组

```powershell
$env:JAVA_HOME='C:\Users\ze233\.gradle\jdks\jetbrains_s_r_o_-21-amd64-windows.2'
$env:ANDROID_HOME='D:\Android\Sdk'
$env:ANDROID_SDK_ROOT='D:\Android\Sdk'
$env:GRADLE_USER_HOME='C:\gradle-home'
.\scripts\gradle.ps1 :app:testDebugUnitTest `
  --tests 'com.mozhi.reader.core.library.IllustrationRepositoryTest' `
  --tests 'com.mozhi.reader.core.media.ImageApiSettingsStoreTest' `
  --tests 'com.mozhi.reader.core.retrieval.AnnotationVisibilityTest' `
  --tests 'com.mozhi.reader.feature.bookshelf.ShelfGroupNavigationTest' `
  --tests 'com.mozhi.reader.feature.bookshelf.TabletBookshelfVisualTest.phoneSwipesSwitchGroupsInBothShelfLayouts' `
  --tests 'com.mozhi.reader.feature.reader.EmbeddedArtAdmissionTest' `
  --tests 'com.mozhi.reader.feature.reader.engine.ChapterStripTest' `
  --tests 'com.mozhi.reader.feature.reader.engine.ChapterTypesetterTest' `
  --tests 'com.mozhi.reader.feature.reader.engine.EmbeddedArtLayoutTest' `
  --tests 'com.mozhi.reader.feature.reader.ReaderViewModelPersistenceTest' `
  --tests 'com.mozhi.reader.feature.reader.render.NovelOverlayRenderingTest' `
  --tests 'com.mozhi.reader.feature.settings.ImageGenSettingsImeTest' `
  -PmoreadTestForks=1 --no-configuration-cache
.\scripts\gradle.ps1 :app:assembleDebug -PmoreadTestForks=1 --no-configuration-cache
```

- 定向测试 12 套共 79 项通过，0 失败、0 错误、0 跳过；全量测试未运行。
- Debug APK：`dist/mozhi-1.24.1-vc121-debug.apk`，62,905,075 字节，SHA-256 `B27E83BCA067D3CDCAECDD3942EE45992594ECD223A453E4D427C76D67E79854`。
- `6e2aaa98` 覆盖安装和冷启动通过；真实生图 API 与正文长按流程交用户验收。
- Room schema 保持 40；APK 使用 Android Debug 签名。

## 1.25.0 多渠道并发生图与正文插图闭环

```powershell
$env:JAVA_HOME='C:\Users\ze233\.gradle\jdks\jetbrains_s_r_o_-21-amd64-windows.2'
$env:ANDROID_HOME='D:\Android\Sdk'
$env:ANDROID_SDK_ROOT='D:\Android\Sdk'
$env:GRADLE_USER_HOME='C:\gradle-home'
.\scripts\gradle.ps1 :app:testDebugUnitTest `
  --tests 'com.mozhi.reader.core.i18n.HardcodedTextRatchetTest' `
  --tests 'com.mozhi.reader.core.i18n.LocalizationResourceParityTest' `
  --tests 'com.mozhi.reader.ui.components.MoReadBottomSheetTest' `
  --tests 'com.mozhi.reader.feature.illustration.ImageStudioGenerationStateTest' `
  --tests 'com.mozhi.reader.ai.media.ImageGenerationChannelResolverTest' `
  --tests 'com.mozhi.reader.ai.media.IllustrationQueueTest' `
  --tests 'com.mozhi.reader.core.media.ImageApiSettingsStoreTest' `
  -PmoreadTestForks=1 --no-configuration-cache
.\scripts\gradle.ps1 :app:testDebugUnitTest :app:assembleDebug `
  -PmoreadTestForks=1 --no-configuration-cache --continue
```

- 13 套定向门禁复测共 87 项全部通过。
- 完整回归 2828 项：2802 通过、8 失败、18 跳过；8 项均与交接文档记录的旧 Room 迁移/旧视觉断言指纹一致。
- `:app:assembleDebug` 成功。Debug APK：`dist/mozhi-1.25.0-vc122-debug.apk`，66,013,505 字节，SHA-256 `809CE2F2F47875793CBC1DFFA2C54DD8810E22DAA5494249E1ADD4013670B446`。
- 同一 APK 已在 `KeyNest_API35` 模拟器覆盖安装、冷启动并验证前台进程，崩溃日志为空；`adb devices -l` 仍无真实手机，因此真机安装、真实 API、真实扣费和真机观感未验证。
- Room schema 保持 40；APK 使用 Android Debug 签名。

## 1.24.0 读小说模式完善与出包验证

```powershell
$env:JAVA_HOME='C:\Users\ze233\.gradle\jdks\jetbrains_s_r_o_-21-amd64-windows.2'
$env:ANDROID_HOME='D:\Android\Sdk'
$env:ANDROID_SDK_ROOT='D:\Android\Sdk'
$env:GRADLE_USER_HOME='C:\gradle-home'
.\scripts\gradle.ps1 :app:testDebugUnitTest `
  --tests 'com.mozhi.reader.core.novel.*' `
  --tests 'com.mozhi.reader.ai.novel.*' `
  --tests 'com.mozhi.reader.core.stage.NovelStageCompilerTest' `
  --tests 'com.mozhi.reader.core.stage.StageCompilerTest' `
  --tests 'com.mozhi.reader.core.datastore.StageSettingsTest' `
  --tests 'com.mozhi.reader.core.database.NovelStageDaoTest' `
  --tests 'com.mozhi.reader.feature.reader.ReaderViewModelPersistenceTest' `
  --tests 'com.mozhi.reader.feature.reader.TapNovelSpeakerTest' `
  --tests 'com.mozhi.reader.core.speech.TapSentenceResolverTest' `
  --tests 'com.mozhi.reader.ai.audiobook.AudiobookCastingPersistenceTest' `
  -PmoreadTestForks=1 --no-configuration-cache
.\scripts\gradle.ps1 :app:assembleDebug --no-configuration-cache
```

- 注意：Windows PowerShell 5.1 解析 UTF-8 无 BOM 的 `scripts/gradle.ps1` 时易因中文字符报错，需使用 `pwsh`（PowerShell 7+）调用 `scripts/gradle.ps1`；跑含 Robolectric 测试时加 `-PmoreadTestForks=1` 避免 `.robolectric-download-lock` 多进程锁冲突。
- 定向单测 13 套共 72 项通过，0 失败、0 错误、0 跳过。
- Debug APK：`app/build/outputs/apk/debug/app-debug.apk`，版本 `1.24.0`（versionCode 120），`62,576,151` 字节。
- 产物：`dist/mozhi-1.24.0-vc120-debug.apk`，SHA-256 为 `607a935db7d00802f8f1a1c1463c726eb99e49548164fe2e68ef45b8d22772cd`。
- 实机覆盖安装（Room `39 → 40`）、UI 截图与真实线上整理/生图由用户真机实测，未在本轮运行。
- 本包为 Debug 证书签名，未配置 `keystore.properties` / `MOREAD_RELEASE_*`，不可作为正式 release 包。
## 1.29.0 演出模式角色资料入口（2026-12-13）
