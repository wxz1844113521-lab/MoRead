# 构建说明（Windows）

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
