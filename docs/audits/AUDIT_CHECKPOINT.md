# AUDIT_CHECKPOINT — PP 当前治理检查点

## 已验收基线

- 仓库 `ttiaogou/FRDM`；分支 `PP-DEV`；HEAD `4dddea282444646bb7a6df8b59f0b0353488b690`；tree `42ef2107e674631f7f455a958782caa3c7abce7e`。
- [Freedom CI 46793127678](https://github.com/ttiaogou/FRDM/actions/runs/46793127678)：架构174/174（77.056s）、新准入3/3、架构硬检测、手势6项、业务13能力组/11份本轮报告、Freedom/OCR APK 构建及 CodeQL 全部通过；正式发布及固定签名步骤跳过，真机 NOT_RUN。
- 现行职责与未结事项分别见[职责表](RESPONSIBILITY_MAP.md)、[审计台账](AUDIT_REGISTER.md)；本检查点不授权施工。

## 当前任务

- BGP-AUD-001（OPEN / VERIFY_PENDING）：第四阶段连续施工，基线 `13dfaa60d50d01222bce14615106b7a9ae6b47cd`、tree `cf51ba44b46e8e5aefcbbf5ff43c94584c4dd085`；历史只读来源 `19ab9864023fe459537868f44668da3e59ae2f8e`。[基线 CI 46884564284](https://github.com/ttiaogou/FRDM/actions/runs/46884564284) 架构、行为、Freedom/OCR debug APK 均 success；CodeQL、verified APK 发布按既有规则 skipped。第三阶段完整历史及剩余限制：[固定检查点](https://github.com/ttiaogou/FRDM/blob/13dfaa60d50d01222bce14615106b7a9ae6b47cd/docs/audits/AUDIT_CHECKPOINT.md)。不以此代替新提交 CI。
- 4A 按职责初筛：434 个 Kotlin 生产文件树；当前业务能力证据映射覆盖三黄金入口及支撑职责。私聊：PrivateMessagesTaskExecutor、AiReplyObservationRuntime、AiReplyDraftCoordinator → PrivateMessagesGoldenClosureTest、MomoIdentityProfileRecoveryTest、MomoPrivateFollowUpRecoveryTest；招呼：ReceivedGreetingsTaskExecutor、共享 AiReplyDraftCoordinator、ReceivedGreetingsSendReturnJournal → ReceivedGreetingsGoldenClosureTest、MomoReceivedGreetingsProtectionTest；浏览：AccountBrowseRuntime、AccountBrowseScheduler、恢复检查点 adapter → BrowseGoldenClosureTest；B04 GestureExecutionCoordinator → GestureRuntimeProtectionTest；B05 RunIncidentEvidenceStore → RunDiagnosticsStabilityTest；B06 两个回复账本 → ReplyLedgerPersistenceTest；B07 OcrBatchAdmissionGate、MomoChatMessageOcrProcessor → OcrProtectionTest/OcrPluginRuntimeProtectionTest。完成职责入口及重要候选的映射，非逐文件逐分支覆盖证明；剩余全链路语义审计继续 OPEN。
- 4B：现行与历史重点对照 ReplyLedgerPersistenceTest、PrivateMessagesGoldenClosureTest 的 SegmentConfirmationFixture，以及旧 LocalReplyTaskRepositoryTest、ReplySegmentTaskTest、VisibleDraftFlowTest、AiReplyObservationRuntimeTest 和 ReceivedGreetingsSendReturnJournalTest。已有独立分段、单段发送证据、拒绝预发送/收据持久化、未知发送不重放、重复业务收据与会话隔离的保护；未发现对同一段任务的持久身份/终态字段被覆盖、全组收据数量相等但索引/请求/会话/收据重复或最终收据不一致的等效注入。历史同名测试不能作为等效证明。
- 4C 冻结本批两个新缺口：G4-01（B06）：LocalReplySegmentTaskRepository.update 原只检查 requestId 与状态迁移；同一 taskId 可改变会话、段位、段数、正文/hash、创建时间，SENT→SENT 可覆盖最终证据。保持原迁移规则，拒绝身份变更和终态覆盖，完全相同的已确认收据重试无写入。G4-02（B01，关联 B02/B06）：AiReplyDraftCoordinator.verifyAllSegmentReceipts 原仅以数量及 SENT/非空证明判定，恢复组和续段还需统一校验身份、索引、段数及唯一收据；在原协调器内复用组校验，最终段读回匹配本次确认，异常保留原事务、禁止提前完成和重发。新增四个行为入口（原 PrivateMessagesGoldenClosureTest 与 ReplyLedgerPersistenceTest），复用现有夹具、三黄金入口及证据映射，无新增/删除文件、架构、状态迁移、手势、页面指纹或 CI 配置变化。
- 4D 隔离 JVM 验证 G4-01：原 LocalReplySegmentTaskRepository Git blob 80946108b50c240d6e3a29346125c87b7b3b57a6、ReplySegmentTask 2cc0cf94e412f1951c877c70d7f1f3298e0046e9 与本地副本 SHA 一致；使用注入 JVM AES/GCM 与精简 envelope 夹具（非 Android Keystore/Gradle），10 个分项基线 1 pass/9 fail，候选源码 10/10 pass（含正常迁移、精确重放不改密文）。G4-02 新黄金组合注入及完整 Gradle/架构/构建 CI PENDING，Android 设备 NOT_RUN；不提前宣称第四阶段完整验收或滚动核销。
- 保留候选：三条业务 checkpoint data store 的读取异常可能清除检查点，apply() 无持久化成功回执；同类缺口需审计全部调用方、异常/过期区分及既有持久化契约后处理，不能简单改同步 I/O 或抛异常（BP-007 等原未结事项）。B04/B05/B07 实际平台边界与其余生产分支没有穷尽；不新增保护文件、不把已有覆盖重复登记。第五阶段仍未开始。

## 最近结项：测试体系重建

| 项目 | 验收结果 |
| --- | --- |
| 七阶段 | CLOSED：基线、结构、迁移、等效性、退役、回归、治理 |
| 架构测试文件 | 55 → 9；55个旧文件已退役 |
| 行为测试文件 | 11，不变；两类合计20 |
| 架构测试用例 | 171 → 174，原171条映射全部保留，新准入3项通过 |
| 等效性 | 171组 AST、19项夹具、280项依赖，无差异；独立171项通过 |
| 防膨胀 | 第15分片与现有检测器准入；无新测试文件/CI Job |
| 耗时 | 原基线119.612s → 正式切换89.539s → 最终77.056s；单次 Python 测量，不代表均值 |
| 最终 CI | 46793127678 success；起止时间差 432s（单次） |

历史证据：[收敛前完整检查点](https://github.com/ttiaogou/FRDM/blob/4dddea282444646bb7a6df8b59f0b0353488b690/docs/audits/AUDIT_CHECKPOINT.md)（含171条逐用例映射、55条退役 blob、各阶段证据）；[收敛前完整审计台账](https://github.com/ttiaogou/FRDM/blob/4dddea282444646bb7a6df8b59f0b0353488b690/docs/audits/AUDIT_REGISTER.md)（含原9条 CLOSED 事项）；[冻结原件](https://github.com/ttiaogou/FRDM/tree/1c8674fecf14b68ba09c9783f2201a03e156477d)。以上均为固定 SHA，不新增归档文件。

## 未结边界

- A08 数据与通信安全覆盖、既有9个失效职责链接、历史恢复证据不确定性及其他原问题，继续在审计台账原位跟踪，不随本次核销。
- BP-007 同步 I/O、BP-010 长期运行压力、截图实际时效/设备取证、签名/安装及 R09-F 设备清单等尚未全部验收；不以工程 CI 替代真机证据。设备矩阵及历史授权见固定历史检查点；[真机行为基线](DEVICE-ACCEPTED-BEHAVIOR-20261129.md)不变。

