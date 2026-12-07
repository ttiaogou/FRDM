# BIR-01-R1 目标职责与物理边界

基线：`PP-DEV` `e1bc4ed7c8a841158751e4ddfe7391d138384e7f`。本文件冻结审计建议，不授权施工。目标只使用既有 9 个 Gradle 模块和依赖方向，不新增层、模块、manager、协调器、恢复中心或第二份事务实现。

## 1. 物理归属

- 业务闭环：`business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/`。仅容纳已有 greeting task flow/controller/executor、checkpoint/recovery adapters、page evidence/recognizer、policy 和 greeting-specific ports/data contracts 的移动版本。移动不是删除业务。
- Momo 平台实现：`app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/`，仅容纳经符号审计证实的 greeting-only Momo list/card/profile/entry/return implementation。公共适配逻辑仍在现有 Momo shared adapter 区域；禁止将整个 `MomoSocialAdapter` 移入子目录。
- 持久化适配：`app/src/main/java/com/freedom/data/social/momo/receivedgreetings/`，承载现有 `MomoSayHiTraversalCheckpointDataStore` 与 `ReceivedGreetingsSendReturnDataStore` 的实现移动。保留当前键、序列化和旧数据读合同，除非另获数据迁移授权。
- 共享业务事务继续位于现有 owner：`AiReplyTaskOwnership`、`ChatMessageReadCoordinator`、`AiReplyDraftCoordinator`、`ContactIdentityManager`、`RecoveryScheduler` 等。共享 owner 不复制到 greetings 目录。
- Composition 留在 `AppCompositionRoot` / `RunSessionCoordinator`；仅保留明确 wiring。未来完全退役时，在同一接入批次去除 task ID、policy、launch mode、route、lease request、watcher/recovery registrations、stores、source export 与活动观测生产者。

## 2. 允许和禁止依赖

允许：greetings 通过现有 `ChatPagePort`/其他当前 contracts 请求页面观察和适配器动作；复用现有业务身份解析、读取/OCR、AI/draft/send、TaskCoordinator、UiWriteAuthorization、GestureApi 与统一恢复能力。方向遵循现有 business→api/port←app adapter/data implementation。

禁止：business 直接依赖 Android/Momo 节点实现；shared transaction 调用 greeting 内部实现；公共能力依赖 task-specific mutable state；复制 OCR/identity/send/recovery/return algorithms；绕过统一 accessibility entry、fresh page/window/generation/lease/write authorization；使用系统 BACK 或旧节点恢复操作；创建第二 task lease 或事务准入。

## 3. 公共子事务及唯一权威

| 事务 | 既有 owner / 入口 | greeting 使用方式 | 保留语义 |
|---|---|---|---|
| 导航/物理返回 | Momo `findPageReturnTarget` → `submitPageReturn` + GestureApi；业务 owner 确认目的页 | 给出当前窗、唯一实时控件和派发事实 | B-11：无 system BACK fallback；无目标则只读重检/恢复 |
| 身份资料采集/解析 | `ContactIdentityManager`（领域决议）；Momo `MomoInboxIdentityCaptureState.ProfileCapture` + platform parser | 传入当前访问绑定并消费 verified ID | private/greeting visit cache 和 instance 分离；不以姓名冒充 verified id |
| 消息读取/OCR | `ChatMessageReadCoordinator`、`MomoChatMessageReader`、`MomoChatMessageOcrProcessor` | task-bound request/response，独立 retry lane | 页面/窗口/代次新鲜；Greeting 禁止历史补读 |
| AI 回复与发送确认 | `AiReplyDraftCoordinator` / reply repository / receipt ledger | 输入 Greeting source binding，读取同会话回执 | unknown send 只读确认；重复 receipt 不重复推进；不复制 coordinator |
| 弹窗安全 | `MomoPopupInspector`/`MomoPopupCandidatePolicy` | 共享 inspect，平台 greeting card 是输入类别 | critical overlay/关闭授权独立保持；只移除精确 greeting exception |
| 私聊↔招呼交接 | `AiReplyTaskOwnership` + task controllers | 一个租约 owner 中的显式业务交接 | 只有父任务请求；子事务继承授权，不另立独占租约 |
| 恢复 | `UnifiedRecoveryTransactionManager`、`RecoveryScheduler`、checkpoint verifier | greeting checkpoint/route adapter 接入 | 不改变统一恢复状态机，不复用过期 node/window |

另外 `MomoSayHiListReturnConfirmationPolicy` 算法被 greeting return、private profile completion、image navigation proof 复用；应在已有 Momo adapter 内一次改名/归位并保留每事务实例。`MomoSayHiPlatformIdentityParser` 同样同时供 greeting/private profile 使用；`normalizeIdentityDisplayName` 被 private draft 使用，不能与 greeting file 整体删除。

## 4. 状态、数据和接入

- Greeting task lifecycle: `ReceivedGreetingsTaskController/FlowController`；遍历 ledger: `MomoSayHiTraversalState`；物理快照/动作瞬态: Momo adapter；收据/返回持久 journal: `ReceivedGreetingsSendReturnJournal`+DataStore；它们不是重复的通用 reply ledger。
- Private traversal/control/checkpoint (`PrivateMessagesTaskController`, `PrivateMessagesTaskExecutor`, `PrivateMessagesPolicy`, `PrivateMessagesTraversalCheckpointRepository`) 为 PRIVATE_ONLY，R1 覆盖原 SHARED_TRANSACTION 标签；保留私聊域。
- Shared identity resolver、AI draft repository、generic message parser、diagnostic history and export 保持原 owner。历史 greeting keys/archives 不默认删除。
- 退役必须先阻止新入口，再 drain/失效在途 lease、scheduled callback、read/model/send operation，unknown send 先只读核实；再解除 route/recovery/store/diagnostic producer；最后清理代码。若旧任务 ID/数据仍由历史 export 消费，保留 decode 兼容。

## 5. 未来隔离实验

在用户另行授权后从精确 PP-DEV SHA 创建临时 worktree；先保存 baseline module tests/build。依据 integration manifest 物理移除 greeting-only 文件并切断显式 route/registration；不得只关配置。临时 fail-on-reference checks 检查 task ID、routes、callbacks、recovery, source export, receipt stores。构建所有 modules/两 APK，运行 private/browse 黄金闭环和 identity/send/recovery/auth/gesture/observability/persistence/archive suites；注入旧 generation callback、old recovery schedule、unknown send、bad lease 和 dangling route。验证无 greet UI/write ingress 且其它业务仍工作。实验分支不合并、不提交 PP-DEV。历史数据策略未定前不能物理清除旧记录。
