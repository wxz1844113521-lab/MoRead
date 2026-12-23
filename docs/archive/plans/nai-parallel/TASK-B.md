# B：NovelAI 生成会话与镜头恢复

先读 `CONTRACT.md`、本工作树 `AGENTS.md`、相关代码地图。方案已定稿，直接实现 B，不重新做全仓研究。

## 实现顺序

1. 在自己的 ai/core illustrationv2 包定义中性输入、镜头/版本/冻结配方/会话状态，含离散正文选段、稳定锚点、正文 hash、已读范围和规则快照。
2. 接真实现有规划/配方/客户端：分析显式触发，按阶段编排规则，能展示最终实际请求字段。若旧 plan 无法精确表达规则，在自己的包写新编排并复用现有客户端/RecipeAssembler，不假装 taskInstruction 等于完全注入。
3. 审核冻结配方、规则指纹、配置指纹、人物与正文快照；修改后失效。未解析变量及必需阶段未支持则阻断并给可修复原因。
4. 建串行会话 runner 和私有版本化状态存储，生成候选、采用、重画版本、明确未开始项续画。不能让成功项自动重发，结果未知须人工确认。
5. 定向测试与交接，提供总控可调用的 service/repository 入口、状态和动作映射。

## 已核验复用入口

- `ai/media/AiMediaGenerationService.kt`：generateIllustration；候选使用 persist=false，保留范围/配置/费用校验。
- `ai/client/AiClientFactory.kt`、`NovelAiImageClient.kt`：已有方案/客户端，不再建 HTTP/Key。
- `ai/media/ImageRecipe.kt` 与 RecipeAssembler：结构化请求。旧 plan 会调用模型并可能保存外貌，旧 request 缓存未命中时可能联网 encodeVibe；不要称它们纯本地。
- `core/library/IllustrationRepository.kt`：keepStudioCandidate/discard；采用默认可删除候选源，多版本引用必须转正式资产或有明确保留策略。
- `core/database/dao/IllustrationDao.kt`：replaceInReader 保留共享引用/历史，不直接删除旧图。
- `core/library/ImageConsistencyRepository.kt`、`ai/novel/NovelWorkbenchRepository.kt`：已读角色/外貌审核，不绕过审核写 DAO。真实角色绑定由总控提供。

旧服务若缺必要扩展，在交接里列出最小改动和适配接口；不要越界直接修改它。可通过自己的依赖接口与真实包装器分离，测试替身只用于测试，生产不得 fake 成功。

## 状态与验收

至少区分未分析、待审核、已审核、排队、请求中、成功候选、已采用、失败、暂停、结果未知/锚点过期；状态转换可测试。首轮多镜头来自用户手动选段创建有序镜头，不做自动整章拆镜。

本地读已冻结预览不调用模型。收费调用须用户明确操作；当前开发只用测试替身，禁止真实收费测试。暂停不撤回已发请求，系统杀进程不保证继续跑。B 只保证本会话串行；旧新队列互斥留总控。

定向验证顺序/审核失效/阶段编排/未解析阻断/候选采用/共享引用/版本有效文件/恢复不重复收费/授权范围/正文 hash 变化。参考已有 ImageRecipe、IllustrationQueue、IllustrationRepository、ReadingScope 测试。

使用共享验证锁；不改 UI、公共导航、Room、Gradle、旧公共服务。写 `docs/handoffs/nai-b.md`，不修改公共交接，不提交/推送/安装/发布。
