# 三窗口直接开工入口

共同方案已经冻结，三路从同一 f5ba94c 起点开发，各自独立工作树。不要全部选择 MoRead 主目录；不需要用户处理 Git。准备文档和本机 AGENTS 是总控放入的已知基线，不要删除、修改或混入功能提交。

## 窗口 A

选择项目目录 `C:\Users\ze233\.codex\worktrees\moread-nai-a\MoRead`，发送：

```text
你负责 MoRead 智绘重构 A 路。方案已冻结，请先确认当前目录为 C:\Users\ze233\.codex\worktrees\moread-nai-a\MoRead，分支为 feature/nai-a-worldbook。读取 AGENTS.md、docs/plans/nai-parallel/CONTRACT.md 和 TASK-A.md，直接按任务实现世界书导入、私有存储、变量与生效预览、独立规则页面，不再重做全仓方案。只改 A 允许路径，公共接线由原对话总控处理；验证使用契约的跨工作树锁。不提交、不推送、不安装、不发布、不调用真实收费服务。准备文档是总控已有改动，不覆盖。收尾写 docs/handoffs/nai-a.md 并给简短完成报告与实际验证结果。
```

## 窗口 B

选择项目目录 `C:\Users\ze233\.codex\worktrees\moread-nai-b\MoRead`，发送：

```text
你负责 MoRead 智绘重构 B 路。方案已冻结，请先确认当前目录为 C:\Users\ze233\.codex\worktrees\moread-nai-b\MoRead，分支为 feature/nai-b-generation。读取 AGENTS.md、docs/plans/nai-parallel/CONTRACT.md 和 TASK-B.md，直接实现 NovelAI 生成会话：真实规划、审核冻结、手选有序镜头、串行候选、采用、重画版本与不重复收费的恢复。不适配 ComfyUI，只改 B 允许路径，公共接线由原对话总控处理；验证使用契约的跨工作树锁。不提交、不推送、不安装、不发布、不调用真实收费服务。准备文档是总控已有改动，不覆盖。收尾写 docs/handoffs/nai-b.md 并给简短完成报告与实际验证结果。
```

## 窗口 C

选择项目目录 `C:\Users\ze233\.codex\worktrees\moread-nai-c\MoRead`，发送：

```text
你负责 MoRead 智绘重构 C 路。方案已冻结，请先确认当前目录为 C:\Users\ze233\.codex\worktrees\moread-nai-c\MoRead，分支为 feature/nai-c-ui。读取 AGENTS.md、docs/plans/nai-parallel/CONTRACT.md 和 TASK-C.md，先做独立包名、标签及原版更新阻断，再按现有概念图实现纸墨 Compose UI 和实际截图。页面只收 state/callback，不造假生成，不改正文页和公共导航；只改 C 允许路径，公共接线由原对话总控处理；验证使用契约的跨工作树锁。不提交、不推送、不安装、不发布、不调用真实收费服务。准备文档是总控已有改动，不覆盖。收尾写 docs/handoffs/nai-c.md 并给简短完成报告与实际验证结果。
```

## 三路完成后

回到原对话发送“三路完成，请读取各工作树交接并整合”。总控直接读取本机文件，负责差异审查、适配、导航/阅读接线、队列互斥、集中验证和实验包。三路完成不是全链路已通过，不需要用户复制代码、搬提交或解决冲突。需要额外授权时总控再说明。
