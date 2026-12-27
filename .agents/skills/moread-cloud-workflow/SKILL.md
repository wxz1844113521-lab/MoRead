---
name: moread-cloud-workflow
description: MoRead Android 项目的个人产品北极星、功能优先级、UI 极简审美红线，以及 Antigravity 远端智能体（Remote Agents）云端开发与 GitHub Actions 验收发布规范。
---

# MoRead 产品准则与云端开发工作流

在 Antigravity 远端智能体或任何 AI 会话中开发 MoRead 时，先对齐产品定位与审美，再严格遵守工程与云端交付红线。

## 一、产品北极星与功能优先级

MoRead 是为用户量身打造的**纸墨感个人沉浸阅读器**，长期随阅读体验与新模型持续迭代（不急于一次性封版）：

- **定位排序**：极简纸墨小说 + 顶级 AI 插图 > 听书/舞台沉浸扩展 > AI 伴读批注。
- **真实高频权重（高 -> 低）**：
  1. 正文阅读 + **零配置自动边读边画**（最高优先级）
  2. 划线/选段直出插图（含 NSFW）
  3. 听书 / 点击句子朗读（TTS）
  4. 舞台 / 视觉小说模式（VN）
  5. 角色档案、世界书、ST 与内置导演预设（默认静默在后台支撑，需要时再展开）
  6. 阅读统计与书架整理
  7. AI 伴读聊天与书边批注（最低优先级，保持折叠让位，不要抢占正文主界面）

## 二、核心体验与演进方向

- **开书即画**：新导入小说默认开书自动边读边画、从前到后稳定上屏，不强制繁琐前置配置；手动重画与批量预画作为按需补充。
- **平时求快 + 按需高还原**：自动边读边画优先保证速度、并发顺滑与顺序正确；手动选段直出或单图重画时支持更精细的上下文与画面还原。优化分镜构图多样性与名场面抓取，避免千篇一律的正面站桩。
- **整章无缝 NSFW 兼容**：不仅手动选段，整章自动配图也要逐步支持无审查模式（遇到成人向/亲密章节自动走无审查提示词模型、自动剥离日常常服、严禁静默回落审查模型）。
- **ST 预设与内置导演共存**：保持 SillyTavern 多图导演预设与内置多镜规划一键切换、各取所长。
- **当前优先路线**：先固化云端远端智能体工作流 -> 再做全 App UI 大扫除与减法 -> 随后推进整章无缝 NSFW 与高还原构图升级。

## 三、UI 审美与交互铁律

- **极简克制 + 商业级纸墨质感**：界面干净留白、零正文遮挡、零底栏穿帮、状态与真实章节名严格一致。
- **拒绝密集胶囊墙与重复开关**：低频项收进二级页，数字与挡位选择统一用清爽单行入口 + 上下滑动纸墨数字滚轮，不在主页堆满 FilterChip 或互相冲突的新旧开关。
- **强掌控感**：任何进行中/失败任务必须一键即可彻底取消；任何不满意的镜头或插图必须可单张删除、重画或清空。

## 四、仓库与分支边界

- **主分支为 `main`**，远端为个人 fork `fork`（`wxz1844113521-lab/MoRead`）；所有推送、分支与标签操作仅限 `fork`。
- 原上游 `ovo066/MoRead` 已改名为远端 `upstream`，**仅只读参考**，其推送地址已锁定为 `DISABLED`：严禁向 `upstream` 推送、删除分支/标签或发起合并。
- `main` 日常提交直接推送到 `fork/main`（常规为快进推送，不强推）；`feature/**` 与 `cloud/**` 仍可用于云端验证分支。
- `v1.39-preview` 是用户手机下载 APK 的直链标签，由云端工作流维护，严禁手动删除、覆盖或改名。
- 严禁将密钥、API Key、Token、`keystore.properties`、`*.jks`、`*.keystore`、`local.properties` 或 `*.apk` 提交进仓库。

## 五、职责分工：云端沙箱写代码，GitHub Actions 跑重构建

- MoRead 使用 `compileSdk = 37` 与 R8/Robolectric（`gradle.properties` 配置了 6 GB Gradle 堆 + 3 GB Kotlin Daemon），每次新建远端会话都会启动全新容器。
- **在远端沙箱内**：做代码阅读、Kotlin/Compose 编辑、静态门禁校验（`python3 scripts/check_governance.py`）、Git 提交与推送。
- **在 GitHub Actions（`.github/workflows/cloud-dev-verify.yml`）内**：执行单元测试、Robolectric 离屏 UI 真渲染画廊（`cloud-ui-preview`）以及打包发布到 fork Releases（日常试手感优先用「极速测试包」`debug` / `fast-apk`，定稿合主线长期看书前再打「精简性能包」`performance`）。
- 本地 16 GB 电脑禁止启动 Java/Gradle；在远端沙箱也仅在确认环境已具备 JDK 21 + Android SDK 37 与足够内存时才本地跑 `./gradlew`，否则一律交给 GitHub Actions。

## 六、代码治理与工程红线

- 每次提交前必须执行 `python3 scripts/check_governance.py` 并保证 **0 违规**：
  - 新增文件严格控制在 `<= 450` 行，普通源码上限 `500` 行；
  - 存量大文件不得超过 `scripts/governance.json` 中的基线行数（优先拆分到独立新文件）。
- **数据库**：非必要严禁修改 Room 数据库版本号或表结构；轻量配置优先使用现有 `DataStore<Preferences>` 或私有 JSON 存储。
- **多语言**：所有面向用户的 UI 文案必须写入 `app/src/main/res/values/` 与 `app/src/main/res/values-en/` 对应资源文件保持双语键对齐，禁止在 Compose 代码中硬编码中文。

## 七、触发云端验收与发包

- 推送分支后，如环境已配置 `GH_TOKEN` 环境变量，可用纯 Python 助手触发与查询云端验收：
  - 查看状态：`python3 scripts/cloud_verify.py status --limit 5`
  - 日常试手感（**优先**，跳过 R8 压缩、复用 Debug 编译缓存提速）：
    - 仅打极速测试包直出：`python3 scripts/cloud_verify.py dispatch --mode fast-apk --release-tag <tag>`
    - 定向单测 + 极速测试包：`python3 scripts/cloud_verify.py dispatch --mode filtered-tests --test-filter "*目标测试*" --build-apk --apk-variant debug --release-tag <tag>`
  - 定稿合主线 / 长期看书（精简性能包，默认 `performance`）：
    `python3 scripts/cloud_verify.py dispatch --mode filtered-tests --test-filter "*目标测试*" --build-apk --apk-variant performance --release-tag <tag>`
  - 等待完成：`python3 scripts/cloud_verify.py wait`
  - 拉取失败单测报告或 UI 画廊：`python3 scripts/cloud_verify.py download --artifact cloud-test-reports --out /tmp/reports`
- 纯文档或 `.agents/` 配置改动提交时，可在 commit message 末尾加 `[skip ci]` 避免无谓触发完整 Android 构建。

## 八、跨窗口与跨端交接账本（开工先读 / 收工必写）

- **唯一主账本**：仓库内 `docs/AGENT_HANDOFF.md` 顶部的 `## 当前快照` 区块（保持 `<= 30` 行，历史记录顺延在 `## 历史记录` 下方）。
- **开工先读**：每次新建远端会话或接手任务时，先读 `docs/AGENT_HANDOFF.md` 顶部快照并跑 `git log -n 5 --oneline`，再开始改动。
- **收工必写**：完成一轮任务、打包或收到「收工存档」指令时，同步覆写 `docs/AGENT_HANDOFF.md` 顶部快照（更新日期、活跃分支、最新 commit SHA、云端 run ID、APK 文件名/更新时间、本轮完成项、未修项与下一步优先级），并在 commit message 末尾加 `[skip ci]` 推到 `fork`（若与代码同提交则无需额外文档 commit）。
- **冲突仲裁**：网页端个人技能 `handoff.md` 仅作跨窗口轻快照；一旦两边进度有差异，一律以仓库 `docs/AGENT_HANDOFF.md`、`git log` 和 GitHub Releases 为准。
