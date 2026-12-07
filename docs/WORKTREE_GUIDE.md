# MoRead 并行开发

## 本地布局

- `MoRead/`：`develop` 集成分支，在这里合并已验收功能。
- `MoRead-worktrees/task-a/`：`feature/task-a`，第一项功能的独立工作目录。
- `MoRead-worktrees/task-b/`：`feature/task-b`，第二项功能的独立工作目录。
- 本地标签 `baseline/moread-1.28.0`：恢复后的 1.28.0 源码快照，提交 `4ce1dd0`。保留公开 1.6.0 为父提交，不补造中间发布历史。

在每个功能目录中分别打开编辑器或 Codex 会话。给任务说明加上该目录绝对路径、功能范围、禁改模块和验收要求。一个功能只在它自己的目录开发与提交。

## 日常命令

以下命令在 `MoRead/` 仓库根目录运行。将 `new-feature` 替换为具体功能的英文短名：

```powershell
git worktree list
git worktree add -b feature/new-feature ../MoRead-worktrees/new-feature develop
Copy-Item -LiteralPath ./local.properties -Destination ../MoRead-worktrees/new-feature/local.properties
```

`local.properties` 是本机 SDK 配置，保持忽略。没有该文件时先配置 Android SDK；新目录不继承原目录的忽略文件和构建产物。不要批量复制密钥、口令、缓存或 APK。新目录首次构建通常较慢。

在对应功能目录内保存并测试：

```powershell
git status --short
git add <本功能文件>
git commit -m "feat: 描述功能"
.\scripts\test.ps1 -ClassPattern '*相关测试类*' --console=plain
```

本机使用 JDK 21。含中文路径时使用 `scripts/gradle.ps1` 或 `scripts/test.ps1` 包装入口。多个 worktree 可同时写代码；本机 Gradle 构建与设备测试先排队运行，避免内存争抢及临时盘符分配冲突。现有包装脚本只对同一工作目录加锁，不能保证跨 worktree 串行。

## 集成

功能审查和定向测试通过后，先确认 `MoRead/` 没有未提交修改，再合并：

```powershell
git switch develop
git merge --no-ff feature/task-a
```

逐个合并、处理冲突，并运行涉及模块的测试。全部整合后再统一跑完整回归。需要把已整合代码带入另一个未完成的功能时，在该功能目录先提交手头修改，再执行 `git merge develop`。

数据库迁移版本、数据库注册、Gradle 配置、依赖版本和公共接口在并行任务开始前协调归属；两个功能改同一个文件仍可能产生合并冲突，worktree 不会自动消除冲突。

## 完成后的目录清理

确认功能提交已合入 `develop`，工作目录干净且没有需要保留的忽略文件，再从原目录执行：

```powershell
git worktree remove ../MoRead-worktrees/task-a
git branch -d feature/task-a
```

不要使用强制删除；未提交文件和本地材料应先处理。本轮只建立本地基线、分支与工作目录，没有推送远端。历史治理报告描述的是建立这些 worktree 之前的状态。
