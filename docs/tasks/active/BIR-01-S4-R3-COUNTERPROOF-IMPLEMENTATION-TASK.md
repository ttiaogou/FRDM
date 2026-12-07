# BIR-01 S4-R3｜施工映射反证、断接清单与剩余施工任务书

**裁决：STATIC_COUNTEREXAMPLES_CONFIRMED / TARGETED_REVERSE_REVIEW_COMPLETE / FULL_CLOSURE_BLOCKED / NOT_IMPLEMENTATION_READY。**

唯一授权分支 PP-DEV，固定基线 588803e4073863ec15443c805bf64c12c75e2b36。本文件为原 S4-R3 成果，不增设新阶段；继承 BIR-01-R2-08-IMPLEMENTATION-TASK.md、S4-R1、S4-R2、07B-1/02 与原冻结行为合同。既有 S1–S3、S4 已完成路径迁移成果保留。以下 S4-A/S4-B/S5 是最终施工任务的确定部分与准入条件，不授权 Codex 推理补齐未决架构或在正式分支删除功能。

## 1. 反证范围与证据级别

通过 GitHub 授权接口读取固定提交、完整目录树（816 个 blob，未截断）、原冻结台账及定向源码。没有本地 checkout 或 Gradle 执行环境；没有 Codex /tmp/bir-s5-simulation.diff.patch 与 /tmp/s5_compile*.log 原件。未运行实际编译、删除、CI、真机；此前 442/381 是施工记录而不是本次复现。静态反证仅证明现行存在不能合法剥离的具体依赖，不能反推修完即必然通过。

- 原30个冻结专属目标：30/30 个新路径存在且旧路径不存在。这个结论是 Git 树级核验，不是行为或消费者闭合。
- 原 LEGACY 1059 行、1059 个唯一 ID；860 个 HOST 记录。保留原台账及阶段状态，未将设计 NOT_RUN 改为 PASS。R2 的53混合、82特殊、17切线不是全1059行施工核销。
- 当前专属目录共有 44 个源码文件：15 / 27 / 2，包括此前新增的 workflow、sample、接口等，不能只按原30文件删除。
- 原 FIXTURE-REFERENCES 的 45 个路径当前均存在；本轮逐文件词面扫描45个测试文件，13个有直接 receivedgreetings 包 import；另读取原 ENGINEERING-REFERENCES 11个规则/证据文件及 source-export workflow。测试词面扫描并非精确语义覆盖或可删方法判定。

## 2. 正向剥离反证（当前代码不可删目录后独立构建）

| ID | 实际源码锚点 | 静态反证 / 裁决 |
|---|---|---|
| CE-01 | R:2–6/43–44/83/102–104,140–141,412–433,604–617,728–743 | 专属类型、默认 cast、实例及路由由共享宿主硬引用；即使去掉构造/registry，原1917–3523、6867–7789 中的专属状态和决策仍在。S4-A 必须迁移执行控制，不是删 import 或加空实现。 |
| CE-02 | R:963–1055、1062–1317、896–953、10950–10965 | return pending binding、atomic callback、发送确认后持久/样本/BACK、binding 及模型故障/恢复仍在 R，违背独立 owner。按 R2 原签名与闭包迁 F/V；原语句同批退役。 |
| CE-03 | A:254–255、259–260、275–276、292–294；W:199–200 | A 构造强制 G repo/ready/filter/matcher，且 lazy W(this)；删除 W 后 A 不能靠删目录独立编译。G repo 由 C 交 W；其余共同能力经原窄操作接入，不新建第二 Adapter。 |
| CE-04 | A:347/3465/3473；W:2966,2983–2989 | P/profile 返回复用真实 G 列表结构事实；整删 W 会破坏私聊归还验证。原目标包、窗口ID、双 window current、结构 fingerprint 一起迁现有 shared/page，A/W 共用；第三方 G 页仍存在，不允许 P 误写。 |
| CE-05 | A:1499–1515；W:303–304,395–418,4721–4722 | W 错持公共导航/拦截 diagnostics signature/time；退役将丢共同取证。迁回 A 现有导航诊断 owner，W 复用原调用；同一 reset、节流、隐私与采样保持。 |
| CE-06 | A:401–411,476–494,814–828,1719–1726,2711–2727,2982–2990,3059–3064,3075/3163/3261/3338/3496/3507,3783–3785 | A 对 W 内部 profile/entry/card/gesture/visit flags 直接读写。按 R2 §5 改原父事务窄事实/回调；G 原 === anchor/visit 不丢；公共 B-29 门禁、P child lock 保留。 |
| CE-07 | R:8683–8743；PrivateMessagesTraversalTaskExecutor.kt:1871–1872；R:7965 | handlePrivateQuotaBoundary 不仅是配对：8685–8709 是私聊历史 terminal return/回执 reconcile，必须保留；8710–8738 原 quota 证据/清理；8739–8742 才是 G 可用时交接。不得整函数搬 I 或随 G 删除。recordViewportUnreadEvidence 的 G active 只作调用前 veto：移到 R:7965 调用前，P 方法只接 snapshot，其余原逻辑不动。 |
| CE-08 | AiReplyTaskOwnership.kt:7–14、129–158、200–212；F import AiReplyTaskYieldReason；G Controller 同 import | yield reason 本来是双父业务的共享结果，按原 R2-07A 裁决归 shared/task/AiReplyTaskYieldReason.kt，非整 paired 目录可删；配额/实际转交 I，P 独立结果及旧 ledger 保留。旧声明退出，不改 enum values/hasNoImmediatelyRunnableWork。 |
| CE-09 | UiWriteAuthorization.kt:10,75,80,82,89；AndroidAccessibilityGateway.kt:728–745；C:844–850 | 只删 G route 不足以证明旧 G ID 不可能获写：现有 final authority 显式接受 G composer 与 global/gesture。隔离副本必须同时断 G 活动允许项，保留 exact lease/route/generation monitor，旧 G scope 若保留也恒拒绝；P composer 不被扩权。 |
| CE-10 | AiReplyDraftCoordinator.kt:195–196,364–378,548/586,651–654,704,1795,2428–2445,2478–2479,2545起,3537,3592,3650 | 共享 draft 已无专属 DTO import，不等于 G 活动决策全部迁出。保留唯一 model/draft/send 锁、journal、origin policy、历史 sourceHash；G 特有调用/准入与回调由 F/C 提供，活跃路由须匹配已注册 policy，旧 G ID 不回退 P；不得删除历史 owner 校验。 |
| CE-11 | R:1576–1583,1628–1654,1818–1872,11331–11342 | G 命名的净化 source 与 quiet 任务/generation 确有 P/共同消费者；迁移 G pending binding / clearModelFailureRetry 与 retained visit 专属部分时，原 renewVisit、private retry clear、invalidate/trace/取消仍 S，保持取消顺序。 |
| CE-12 | F:52–56,168–179；R:415–432 | 原 LEGACY-0453 receivedGreetingsPageRecognizer 已无同名旧字段；现 inline MomoReceivedGreetingsPageRecognizer 传 F，F 原 pageRecognizer 保留；不是丢失功能。归 C/F 唯一组合接缝，R inline 构造退出；原 watcher 350L/8/fallback bounds 不变。 |

## 3. 反向证据：当前专属包的直接 import（仅固定已读生产宿主）

下列为真实词面引用，不代表每条均为活跃调用；不用它推算编译诊断数。S4 后 R/A 公共执行体不能持有 G 具体类型，C/registry 只允许已登记可断接组合。

| 文件 | import 数 | 具体 import 行 |
|---|---:|---|
| business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt | 11 | 2 com.freedom.features.aireply.receivedgreetings.GreetingChatBinding；3 com.freedom.features.aireply.receivedgreetings.ReceivedGreetingsTaskController；4 com.freedom.features.aireply.receivedgreetings.ReceivedGreetingsTaskFlowController；5 com.freedom.features.aireply.receivedgreetings.hasOffscreenGreetingChatLocators；6 com.freedom.features.aireply.receivedgreetings.ports.MomoSayHiTraversalCheckpointRepository；43 com.freedom.features.aireply.receivedgreetings.recovery.ReceivedGreetingsCheckpointVerification；44 com.freedom.features.aireply.receivedgreetings.recovery.ReceivedGreetingsRecoveryRouteAdapter；83 com.freedom.features.aireply.receivedgreetings.GreetingReplySource；102 com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsBackResult；103 com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsTraversalStatus；104 com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsPageArrivalStatus |
| app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt | 37 | 2 com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsWorkflow；3 com.freedom.adapters.social.momo.receivedgreetings.EntryTargetStabilityResult；4 com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsAdmissionDiagnostic；5 com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsEntryPosition；6 com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsEntryPositionMemory；7 com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsEntrySearchController；8 com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsEntryTapDecision；9 com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsEntryTapPolicy；10 com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsPositionReason；11 com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiAutonomousBrowseController；12 com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiCardListTapDecision；13 com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiCardListTapPolicy；14 com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiListSnapshotCoordinator；15 com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiListSnapshotRecoveryPolicy；16 com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiNavigationFlowController；17 com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiNavigationPhase；18 com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiRowClickHitPolicy；19 com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiRowClickHitResult；20 com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiRunGenerationGuard；21 com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiSafeTargetValidationRetryPolicy；22 com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiTapReadiness；23 com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiTapReadinessPolicy；24 com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiTraversalState；25 com.freedom.features.aireply.receivedgreetings.ports.MomoSayHiTraversalCheckpointRepository；26 com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsSendReturnJournal；27 com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsSendReturnPhase；28 com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsSendReturnRepository；30 com.freedom.features.aireply.receivedgreetings.ReceivedGreetingsEntryBoundaryPolicy；43 com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsEntryViewportEvidence；45 com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsIdentityFingerprintPolicy；47 com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsAvatarTargetPolicy；79 com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsRowNavigationDiagnostics；83 com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsNavigationEvidencePolicy；180 com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsBackResult；181 com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsTraversalStatus；182 com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsPageArrivalStatus；185 com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsPagePort |
| app/src/main/java/com/freedom/app/AppCompositionRoot.kt | 7 | 2 com.freedom.data.social.momo.receivedgreetings.MomoSayHiTraversalCheckpointDataStore；3 com.freedom.data.social.momo.receivedgreetings.ReceivedGreetingsSendReturnDataStore；4 com.freedom.features.aireply.receivedgreetings.ports.MomoSayHiTraversalCheckpointRepository；5 com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsSendReturnRepository；6 com.freedom.features.aireply.receivedgreetings.toReplySourceEvidence；51 com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsReturnTargetPolicy；52 com.freedom.adapters.social.momo.receivedgreetings.MomoReceivedGreetingsCardDeckFacts |
| business/src/main/kotlin/com/freedom/features/aireply/policy/AiReplyPolicyRegistry.kt | 1 | 2 com.freedom.features.aireply.receivedgreetings.policy.ReceivedGreetingsPolicy |

## 4. 确定的三目录删除集合（仅 S5 临时副本）

- `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/`：15 文件。
- `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/`：27 文件。
- `app/src/main/java/com/freedom/data/social/momo/receivedgreetings/`：2 文件。

冻结基线文件列表（新增施工专属文件须登记到同一三目录；共享文件不准列入目录删除）：

- `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsAdmissionDiagnostic.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsAvatarTargetPolicy.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsCardDeckFacts.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsEntryPositionMemory.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsEntrySearchController.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsEntryTapPolicy.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsEntryViewportEvidence.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsIdentityFingerprintPolicy.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsNavigationEvidencePolicy.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsReturnTargetPolicy.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsRowNavigationDiagnostics.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsWorkflow.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiAccessibilityInspector.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiActiveCardResolver.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiAutonomousBrowseController.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiCardListTapPolicy.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiListSnapshotCoordinator.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiListSnapshotRecoveryPolicy.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiNavigationFlowController.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiNicknameClickHitPolicy.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiRowClickHitPolicy.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiRunGenerationGuard.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiTapReadinessPolicy.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiTraversalCheckpointStore.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiTraversalState.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/sample/MomoReceivedGreetingsSampleMapper.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/sample/MomoReceivedGreetingsSampleRecorder.kt`
- `app/src/main/java/com/freedom/data/social/momo/receivedgreetings/MomoSayHiTraversalCheckpointDataStore.kt`
- `app/src/main/java/com/freedom/data/social/momo/receivedgreetings/ReceivedGreetingsSendReturnDataStore.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/GreetingReplySource.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ReceivedGreetingsChatEvidence.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ReceivedGreetingsEntryBoundaryPolicy.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ReceivedGreetingsTaskController.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ReceivedGreetingsTaskExecutor.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ReceivedGreetingsTaskFlowController.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/observation/MomoReceivedGreetingsPageRecognizer.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/observation/ReceivedGreetingsPageArrivalWatcher.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/policy/ReceivedGreetingsPolicy.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ports/MomoSayHiTraversalCheckpointRepository.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ports/ReceivedGreetingsPagePort.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ports/ReceivedGreetingsSendReturnJournal.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/recovery/ReceivedGreetingsCheckpointVerification.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/recovery/ReceivedGreetingsRecoveryCheckpointAdapter.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/recovery/ReceivedGreetingsRecoveryRouteAdapter.kt`

### 4.1 原30冻结目标逐项 Git 树反证

| ID | 旧路径状态 | 目标状态 | 目标文件 |
|---|---|---|---|
| BIR-PROD-115 | ABSENT | PRESENT | app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsAdmissionDiagnostic.kt |
| BIR-PROD-116 | ABSENT | PRESENT | app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsEntryPositionMemory.kt |
| BIR-PROD-117 | ABSENT | PRESENT | app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsEntrySearchController.kt |
| BIR-PROD-118 | ABSENT | PRESENT | app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsEntryTapPolicy.kt |
| BIR-PROD-120 | ABSENT | PRESENT | app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiActiveCardResolver.kt |
| BIR-PROD-121 | ABSENT | PRESENT | app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiAutonomousBrowseController.kt |
| BIR-PROD-123 | ABSENT | PRESENT | app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiCardListTapPolicy.kt |
| BIR-PROD-126 | ABSENT | PRESENT | app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiListSnapshotCoordinator.kt |
| BIR-PROD-127 | ABSENT | PRESENT | app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiListSnapshotRecoveryPolicy.kt |
| BIR-PROD-129 | ABSENT | PRESENT | app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiNavigationFlowController.kt |
| BIR-PROD-130 | ABSENT | PRESENT | app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiNicknameClickHitPolicy.kt |
| BIR-PROD-135 | ABSENT | PRESENT | app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiRowClickHitPolicy.kt |
| BIR-PROD-136 | ABSENT | PRESENT | app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiRunGenerationGuard.kt |
| BIR-PROD-137 | ABSENT | PRESENT | app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiTapReadinessPolicy.kt |
| BIR-PROD-138 | ABSENT | PRESENT | app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiTraversalCheckpointStore.kt |
| BIR-PROD-139 | ABSENT | PRESENT | app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiTraversalState.kt |
| BIR-PROD-195 | ABSENT | PRESENT | app/src/main/java/com/freedom/data/social/momo/receivedgreetings/MomoSayHiTraversalCheckpointDataStore.kt |
| BIR-PROD-196 | ABSENT | PRESENT | app/src/main/java/com/freedom/data/social/momo/receivedgreetings/ReceivedGreetingsSendReturnDataStore.kt |
| BIR-PROD-274 | ABSENT | PRESENT | business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/observation/MomoReceivedGreetingsPageRecognizer.kt |
| BIR-PROD-282 | ABSENT | PRESENT | business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ReceivedGreetingsChatEvidence.kt |
| BIR-PROD-283 | ABSENT | PRESENT | business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/recovery/ReceivedGreetingsCheckpointVerification.kt |
| BIR-PROD-284 | ABSENT | PRESENT | business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/observation/ReceivedGreetingsPageArrivalWatcher.kt |
| BIR-PROD-285 | ABSENT | PRESENT | business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/recovery/ReceivedGreetingsRecoveryCheckpointAdapter.kt |
| BIR-PROD-286 | ABSENT | PRESENT | business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/recovery/ReceivedGreetingsRecoveryRouteAdapter.kt |
| BIR-PROD-287 | ABSENT | PRESENT | business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ReceivedGreetingsTaskController.kt |
| BIR-PROD-288 | ABSENT | PRESENT | business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ReceivedGreetingsTaskExecutor.kt |
| BIR-PROD-289 | ABSENT | PRESENT | business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ReceivedGreetingsTaskFlowController.kt |
| BIR-PROD-322 | ABSENT | PRESENT | business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/policy/ReceivedGreetingsPolicy.kt |
| BIR-PROD-330 | ABSENT | PRESENT | business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ports/MomoSayHiTraversalCheckpointRepository.kt |
| BIR-PROD-333 | ABSENT | PRESENT | business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ports/ReceivedGreetingsSendReturnJournal.kt |

## 5. 剩余 S4-A 施工任务（已确定职责与切线）

仅以通过本文件准入条件后的冻结映射施工。执行顺序按依赖闭包，不新设审计阶段；同批迁移与原位退役，禁止留长期 wrapper/alias/no-op 实现。

1. F 接收 R:172/185/199/207/233/251/255 原7回调；G port/repo 从 R:140/219/222 改由 C 传 F/V。F 仍使用原 lease port（AiReplyTaskLeaseOwner 实例唯一），V 原 verifier 实例唯一；R:412–433/604–617/728–743 只余中性生命周期/注册接缝。F 不持有整个 R，R 不持有 G mutable DTO。C 的具体回调及原语义见 §6。
2. R:896–1055 和1062–1317、1356/1373、10950–10965 整个 G 专属方法/字段/类型搬 F/V，直接采用 R2 §1 原签名；F 已有 binding/model lane/confirmedSend 状态不复制。pending return 保留原 atomic callback-once、同线程同步与 scheduler 异步、schedule failure false、lease/visit/run 与 safe BACK；确认发送先 journal、后 sample、后 BACK、后双快照。旧声明及私有方法体同一提交退出。
3. R2 §2 53项、§3 B01–B17/X01–X09 切线实施；R:767–800、803–833 单 scheduler、失效日志与原 guard 顺序不动；G 只通过本次绑定校验，P callback 必须检查自己原请求，禁止因 G absent 将旧 G 回调投递给 P。1917–3523 与6867–7789 不整函数搬；共有 page read、OCR、send result、trace、recovery reducer 保持唯一。R:11331–11342 的共同取消/renewVisit 顺序及 P 清理保持。
4. CE-07 修正原 R2 的粗分组：P terminal-return 历史清理和 durable confirmation reconciliation 继续由现有 P owner，I 只配对调度。R:8739–8742 的 G 可用性检查在 I 接缝；G absent 不产生 handoff、pair wake、阻塞或假回执。R:7965 先保留原 G active gate，再调用 P.recordViewportUnreadEvidence(snapshot)，移除 P 方法的业务间布尔参数。P 现有独立回归不删。
5. CE-08 共享 yield enum 归原已批准 shared/task 路径；按现行 imports 同步改接，原 enum 定义移除；quota 和跨任务轮换仍 I。R2 legacy 82项逐行核销（旧位不存在+实际新 owner+消费者切流，不能仅同名）；其中 0453 按 CE-12。
6. A/W 按 R2 §5 逐条：共同 fingerprint 方法移 shared/page、共同 navigation diagnostic 回原 A/共享 inspector；W 自治 card/profile/busy/position/identity/lifecycle/sample，A 只消费中性证据；A:254–260 的 G repo/readiness/filter 组合接线与 A:292–294 W 构造不留公共硬依赖。所有共享 root/window/GestureApi、profile lock、readiness、diagnostics、sample store 使用现有唯一实例；G 的 card/lease/request/target/window/Activity 空值规则保持 B-29 原契约，未注册不允许 card 写。原 W 28 host.member 词面清单在 R2 §5.1，具体对象型闭包未核销不得施工猜测。
7. S4-A 验收：原三业务 Golden、原运行时/任务/平台身份/观察/恢复/AI 保护全部通过；architecture hard checks 及原适用 CI；同批实际迁移/旧实现退出记录与完整 diff。不得借架构断言仍查旧位置而降低保护，只能按同一行为合同重新指向唯一新 owner。S4-A 一次原子提交，实际 CI 通过后连续进入 S4-B。

## 6. 剩余 S4-B 外部接入精确断接（已读锚点 + 保留项）

本节列出当前源码上已经确认的组合触点。最终 S5 白名单必须是 S4-B 完成后的文件+符号+准确代码块/配置项+删除动作；**当前行号不是迁移后的直接删除脚本**。禁止把 G 业务移到另一公共文件再让 S5 删除大段公共算法。

| 编号 | 现行文件/符号与位置 | 正式 S4-B 收敛 / S5 可断接操作 | 保留 |
|---|---|---|---|
| D01 | AppCompositionRoot.kt:129–143 registerEntryPageRoutes；134–138 G registration | G 独立注册项；S5 去 G route block | P/browse routes、同一 fingerprint owner |
| D02 | AppCompositionRoot.kt:410/418/433/436–447/515/573–574 | G route mapping/mode、G→P held navigation 和 recovery pending hook 归 C/I；S5 仅移 G arm/变量与 retry 条件 | 原 generation/observation gate、P/browse route dispatch、不将未识别页认作 P |
| D03 | RunSessionCoordinator.kt:442 allowlist；663 comment | S5 allowlist 仅去 G ID，原 P 条件不动；历史说明保留 | page task lifecycle/lease 独占 |
| D04 | AppCompositionRoot.kt:202–206/221–222/836–840/983/1202/1204/1302 | G traversal/send-return/recovery schedule repo 与 pagePort 注入、stop clear 精确归 C；S5 移 G 依赖组与其 clear hook | P repo、recovery manager、存量文件不 purge |
| D05 | AppCompositionRoot.kt:1026–1028/1078–1097/1104–1106/1110–1114/1129–1131/1135–1137/1177–1179 | 原7回调直接改 F，S5 删 G callback 注册；保留 current-only/history clear、source.toReplySourceEvidence、retryable failure/no-reply 等真实语义 | P onSend、draft/ledger/回执/唯一 AI owner |
| D06 | AppCompositionRoot.kt:962–969 capturePreSendOutgoingKeys | BOUND_SOURCE_HASH G 注册改专属 captured source provider；S5 断 provider 后旧 G 不能得到有效 baseline；ORIGINAL_VISIT_LINK P arm 原样 | shared source policy enum 可保留、原 baseline 独立性 |
| D07 | AiReplyPolicyRegistry.kt:2,13；AiReplyTaskPolicyDefaults.kt:10 | S5 去 import 和 G policy arm；CURRENT_WINDOW_ONLY G 默认若无其他消费归专属，P scope 不变；unknown null | 原政策契约与历史字段 |
| D08 | R:4666–4676 route lookup/5126–5156 owner claim/release；G route registration :604–617 | S4-A 组合改接后，S5 只移 G route/owner/handler registration；旧 task 只能拒绝/清退，不映射 P | shared primaryRecoveryAdapterForTask、P 路由、原 lease/release |
| D09 | AppCompositionRoot.kt:872–873 matcher/classify；MomoSocialAdapterComponents.kt:112–113/136/146 | G return matcher / expected content facts 专属注入可移除；缺 G provider 的 G return 不执行；共同 matcher/popup 判定保持 | MomoNavigationController.kt:42,161,178,225,256–269，GREETINGS 外部事实/拒绝保护；其他返回源不动 |
| D10 | A:401–411 / Components:195–196/208–209 / MomoGesturePageReadinessInspector.kt:31–32/174–203/223–226 | G profile evidence provider 可断，P inflight 原优先；共同 profile permit 窗口检查保留 | P 身份、shared list fingerprint、card 外部结构拒绝 |
| D11 | A:3527–3583/3894–3895；MomoChatSessionSampleStore.kt:94–95/156/547–552/566/650/730/746–748/785/841 | G recorder/attribution/run hooks 断接；共享 store 无注册输出0/false/true/null原投影 | 单 archive/monitor、历史 schema/greetingRowKeyHash、旧 ZIP；metadata store 无 G 词面引用 |
| D12 | UiWriteAuthorization.kt:75/80/82/89；Gateway:734–739；C:844–850 | S5 仅撤 G 活动授权项：VERIFIED_GREETING_COMPOSER 拒绝（可保留 enum 以验证旧 scope 被拒），GLOBAL_NAVIGATION/AUTONOMOUS_GESTURE allowlist 去 G，C 两个 OR G permits 去除；Gateway 保留 P 的 withBoundAuthorizedWrite。不得从公共 gate 删 exact lease 检查。 | P/Browse/Nearby 及同一 final authority；旧 G lease 负例 |
| D13 | shared/reply/AiReplyDraftCoordinator.kt:548/586/1795/2433 policy resolve；195/364/3592/3650 G API | G 活跃 API 通过 G registration/原 source policy 接入；S5 无 G policy 时拒 G 请求；G 特定回调去除。历史 owner proof 2428–2445、原 hash 字段不动，不能将旧 G source 当 P | 原 lock/journal/send confirmation/unknown 不重发；active hardcoded route allowlist 仍需逐点核销 |
| D14 | RunDiagnosticsManager.kt:160/162/2037/2039/2307/2309/2363/2365/2735/2795；RunIncidentEvidenceStore.kt:543/586；RunIncidentAiExport.kt:193/689/691 | 这些大部分是统计/分类/历史读取；不因词面删除，S5 只断 G active producer。历史 G incident 可继续读取且不产生任务/写权 | 统一 export、计数/旧证据、历史隐私；RunIncidentHistoryStore 无 G 词面命中 |
| D15 | AiReplyModeRuntimeAdapter.kt:47；TaskLaunchParameters.kt:8 | 本次实读仅注释命中，不据旧 manifest 盲删 launch 字段；真实活动入口在 D01/D02/D03，其他配置消费者仍须反证 | 原配置、默认参数、模式 |
| D16 | MomoChatPageModels.kt:15–17 receivedGreetingsListChatPagePlaceholder | 纯 G list inspector 的调用应归 G；若退役后共有外部页防误写仍消费，保持中性 NON_CHAT placeholder 和原 Activity hint；不能以词面判删除 | 无 message/composer/locators 的事实 |
| D17 | .github/workflows/export-pp-source-txt.yml:66/74/77 | S5 仅移实际 G 专属 export 选择项（MomoReceivedGreetingsAdmissionDiagnostic / MomoSayHiAccessibilityInspector / MomoSayHiListSnapshotCoordinator），共享原已迁 MomoNavigationEvidenceInspector 等按现行事实保留 | 其他导出、正式 workflow 触发及门禁 |

## 7. 原45测试文件反向复核与隔离副本测试断接

所有原 FIXTURE-REFERENCES 路径当前存在，且均已读取。下列数量是本次 grep 风格词面扫描；有 import 的文件必须分类到实际 fixture/方法，未发现 import 也可能含旧 task-ID/行为断言。**不授权删除任何混合测试整文件或放松有效断言。**

| 测试文件 | greeting/sayhi 词面或直接 import 情况 | S4/S5 保留/退出裁决 |
|---|---|---|
| app/src/test/java/com/freedom/adapters/social/momo/MomoIdentityProfileRecoveryTest.kt | 12个G import；187/238/377/416/890/934/1024/1057；2054/2109/2313/2588 | 共享 identity/profile 及私聊误识别防御保留，尤其2054 入口非私聊；只G row/entry特有场景退出 |
| app/src/test/java/com/freedom/adapters/social/momo/MomoReceivedGreetingsProtectionTest.kt | 33个G import；462/465/3484等 | 正式保留；隔离仅G-specific入口/用例；共用身份/页面/导航/动作负例保留；不可按文件名判全部专属 |
| business/src/test/kotlin/com/freedom/features/aireply/AiReplyObservationRuntimeProtectionTest.kt | 8个G import；139处 Runtime/port 构造等命中 | 混合；保留 P/共享测试，G 特定 fixture/callback 场景仅隔离退出；319/355/441/1301/1428/1726/1788/2293/2322/2489/2509 等必须按原语义裁决，不能只按方法名删 |
| business/src/test/kotlin/com/freedom/features/aireply/BusinessMessageSessionProtectionTest.kt | 8个G import；5202/5232/5870/6450 | G physical boundary 特有场景分离；6450共同 read drain gate 保护保留 |
| business/src/test/kotlin/com/freedom/features/aireply/BusinessPageObservationProtectionTest.kt | 5个G import；269 | G watcher 专有场景退出；通用 bounded observation 与证据不降 |
| business/src/test/kotlin/com/freedom/features/aireply/BusinessRecoveryAdmissionProtectionTest.kt | 5个G import；190 | G-specific admission 场景退出；通用 live READY/无节点不等授权保留 |
| business/src/test/kotlin/com/freedom/features/aireply/BusinessTaskAuthorityProtectionTest.kt | 6个G import；195/270/284/294 | G flow fixture 和跨G handoff 场景仅隔离退出；通用 exact lease、转交/撤权负例保留 |
| business/src/test/kotlin/com/freedom/features/aireply/PrivateMessagesGoldenClosureTest.kt | 11个G import；27处 Runtime/port 位置，167 frozen source hash、2275 old greeting lease | 私聊黄金不可删除；2833、2857、3011等27处构造按新合同改接；167纯G hash场景可随G退役，2275旧租约跨任务拒绝仍须保留等效负例；其余混合 fixture 精确拆分 |
| business/src/test/kotlin/com/freedom/features/aireply/ReceivedGreetingsGoldenClosureTest.kt | 16个G import；204/1206/1837/1865 fixture；85主闭环 | 正式三黄金保留；隔离副本移 G 主闭环入口及 G-only 场景，339 suspended private cross-task 与共享恢复保护按实际归属保留或等效原负例，不机械删共享断言 |
| business/src/test/kotlin/com/freedom/features/aireply/ai/AiReplyDecisionAndDraftProtectionTest.kt | 2个G import | 仅G policy/current-only 专属例退出；原 AI request/dedup/security/unknown send 保留 |
| app/src/test/java/com/freedom/adapters/accessibility/android/AndroidPageObservationProtectionTest.kt | 4行 1057/1120/1125/1128 | 保留共同 observation/历史或旧ID负例 |
| app/src/test/java/com/freedom/adapters/accessibility/android/AndroidServiceLifecycleProtectionTest.kt | 1行 563 | 保留共同 lifecycle |
| app/src/test/java/com/freedom/adapters/ai/AiTransportSecurityProtectionTest.kt | 0 | 保留 |
| app/src/test/java/com/freedom/adapters/social/momo/MomoBrowsePageEvidenceProtectionTest.kt | 无G import | 保留 |
| app/src/test/java/com/freedom/adapters/social/momo/MomoPageObservationProtectionTest.kt | 无G import；153 sharedProfileAndGreetingReturn... | 共享 profile/return 证据保护保留 |
| app/src/test/java/com/freedom/adapters/social/momo/MomoPrivateFollowUpRecoveryTest.kt | 4个G import；612/650、1296、2088 | 保留 P followup/旧lease拒绝/嵌入卡非消息；G-only fixture 按确切用途断接 |
| app/src/test/java/com/freedom/application/monitor/AppMonitorObservationProtectionTest.kt | 4行 472/480/481/493 | 保留 monitor |
| app/src/test/java/com/freedom/application/runtime/AppEntryAuthorityProtectionTest.kt | 8行 28/29/90/132/139/143/147/149 | 保留其他 routes、拒绝旧G；仅 G active registration 期望退役 |
| app/src/test/java/com/freedom/application/runtime/RunSessionLifecycleProtectionTest.kt | 26行 | 保留 run/lease/lifecycle，移纯G活动例 |
| app/src/test/java/com/freedom/architecture/TestSourceResolver.kt | 0 | 保留 |
| app/src/test/java/com/freedom/data/RunDiagnosticsStabilityTest.kt | 1个G import；66行，4594/4609 G admission diagnostic fixture | 历史诊断/统一ZIP/故障证据全部保留；仅G-only diagnostic fixture 场景分离 |
| app/src/test/java/com/freedom/data/database/ReplyLedgerPersistenceTest.kt | 4行 84/86/92/96 | 历史 journal/hash/schema 保留 |
| app/src/test/java/com/freedom/ocr/OcrProtectionTest.kt | 0 | 保留 |
| business/src/test/kotlin/com/freedom/features/accountbrowse/BrowseGoldenClosureTest.kt | 0 | 必须完整保留并执行 |
| business/src/test/kotlin/com/freedom/features/aireply/ai/BusinessOcrContextProtectionTest.kt | 0 | 保留 |
| business/src/test/kotlin/com/freedom/features/aireply/ai/BusinessReplyLedgerProtectionTest.kt | 0 | 保留 |
| business/src/test/kotlin/com/freedom/features/aireply/domain/contact/BusinessContactLedgerProtectionTest.kt | 0 | 保留 |
| business/src/test/kotlin/com/freedom/features/gesture/BusinessGestureChoreographyProtectionTest.kt | 0 | 保留 |
| business/src/test/kotlin/com/freedom/features/recovery/BusinessRecoveryProtectionTest.kt | 4个G import；64行，221/222/226/235/238/239/261/263等 | 保留共同 reducer、checkpoint、安全恢复；仅G adapter 特有 fixture/场景退出 |
| core/src/test/kotlin/com/freedom/core/accessibility/api/AccessibilityEntryAuthorityTest.kt | 0 | 保留 |
| core/src/test/kotlin/com/freedom/core/accessibility/diagnostics/NodeDiagnosticProtectionTest.kt | 0 | 保留 |
| core/src/test/kotlin/com/freedom/core/accessibility/event/AccessibilityEventObservationTest.kt | 0 | 保留 |
| core/src/test/kotlin/com/freedom/core/accessibility/events/InputEventObservationTest.kt | 13行 619/623/626/634/644/654/659/665/771/774/777/785/791 | 保留共同输入来源/旧任务拒绝 |
| core/src/test/kotlin/com/freedom/core/accessibility/inspector/NodeInspectionProtectionTest.kt | 0 | 保留 |
| core/src/test/kotlin/com/freedom/core/accessibility/overlay/OverlayGeometryProtectionTest.kt | 0 | 保留 |
| core/src/test/kotlin/com/freedom/core/accessibility/query/NodeQueryProtectionTest.kt | 0 | 保留 |
| core/src/test/kotlin/com/freedom/core/logging/DiagnosticPolicyProtectionTest.kt | 7行 945/1037/1038/1039/1131/1191/1197 | 保留历史标签/共同隐私诊断 |
| core/src/test/kotlin/com/freedom/core/runtime/RuntimeAuthorizationProtectionTest.kt | 43行含G scope/lease | 正式原正负例保留；隔离 G 许可正例变成不存在业务时应拒绝的产品范围断言，原 stale/wrong route/wrong generation P/B/N 负例不改；不得为通过减安全 |
| core/src/test/kotlin/com/freedom/core/runtime/RuntimeLifecycleProtectionTest.kt | 0 | 保留 |
| core/src/test/kotlin/com/freedom/core/runtime/RuntimePageObservationTest.kt | 5行 80/83/93/620/623 | 保留共同 observation/未知 route |
| gesture/gesture-core/src/test/kotlin/com/freedom/core/accessibility/gesture/GestureDynamicsPolicyTest.kt | 0 | 保留 |
| gesture/gesture-core/src/test/kotlin/com/freedom/core/accessibility/gesture/GestureGeometryPolicyTest.kt | 0 | 保留 |
| gesture/gesture-core/src/test/kotlin/com/freedom/core/accessibility/gesture/HorizontalSwipePolicyTest.kt | 0 | 保留 |
| gesture/gesture-runtime/src/test/kotlin/com/freedom/application/gesture/GestureRuntimeProtectionTest.kt | 3行 284/696/1436 | 保留共同手势入口及拒绝过期 lease |
| ocr-plugin/src/test/java/com/freedom/ocr/plugin/runtime/OcrPluginRuntimeProtectionTest.kt | 0 | 保留 |

## 8. 工程规则的反向核对与原门禁保留

以下为原11工程文件实际引用的确定锚点。S4 正式分支仅 retarget 原归属和切线证明；S5 临时副本只解除退役 G 存在/执行要求，不删除共同规则。混合规则具体断言尚未全部编译级重构，不能把下表直接当可删除整函数清单。

| 文件 | 现行引用及必须保留 |
|---|---|
| test_ai_boundaries.py | 33 policy path；132/144/170/182/190/214/254/329/338；P history/unknown policy/AI owner/过滤不串线保留；G source/policy/Workflow 路径重定位或仅隔离断 G requirement。 |
| test_entry_authorization.py | 18–19 NAV/WORKFLOW；136/159/180/200/302/615/626；保留共同 live READY、lease、terminal、P followup；B-29 card 原具体 guards 正式分支不得放宽。 |
| test_gesture_safety.py | 331/334 读取 W；隔离仅去不存在 W 的读取，仍对所有剩余 adapter/gesture 路径执行原安全断言。 |
| test_lifecycle_recovery.py | 97/219/243/295/353/538/575/922/1430，route/verifier/watcher；S5 只去G route 期望，原 P/Browse/共享恢复仍必须存在，不能删除整 mixed guard。 |
| test_responsibility_ownership.py | 30–31/125/129/269/335–336/386/408/425/609/655/662/846–848/865/1344/1370–1371，原owner/path/duplicate checks；S4 迁后精确指向新 owner，S5 只退出 G-specific owner 登记。 |
| test_page_observation.py | 17/18/20、30/84/633/692/778/800；共享 event pipeline、P profile/窗口核验不可删。 |
| test_observability.py | 207/216/240/617；shared sample/queue/incident/export 保留，隔离只去 G recorder 存在断言。 |
| test_engineering_delivery.py | 362/370/386/404/412；正式3 golden 门禁不变，隔离仅按产品范围保留两独立 golden 且注入退化仍能拒绝。 |
| verify_business_results.py + business_capability_evidence.json | 原 G suite/required scenario 选择（JSON 7/68/70/156–157/226/228/244/300/303/346/385/394/406/491/501等）；S5 仅移纯 G 独立要求，不允许共享能力失去真实证据，不伪造报告。 |
| verify_boundaries.py | 225–226、972/977、1233/1267、1407/1444/1508/2116/2172–2175/2216/2240/2343–2346/2685 等；按新 owner retarget；S5 只去 G 存在要求，保留唯一入口、状态 owner、所有剩余业务边界/安全断言。 |

## 9. S4-B 与 S5 连续执行任务及验收

S4-B：完成 C/I/A/G 外部接缝收敛，清理所有旧具体依赖；§6 逐项生成最终精确白名单（实际 S4-B SHA、file、symbol、代码块、断接动作、历史保留、对应测试/工程条款）。与1059 LEGACY 原ID对照，每项记录 MOVED_RETIRED / KEEP_SHARED / KEEP_HISTORY / INTEGRATION_ONLY 或 BLOCKED + 证据；原30只核销不重做。正式分支三 golden 与全部适用 CI；同一批原子提交，不按文件散交，不中途等待人工确认。若残留间接闭包缺证据，停止在本阶段而非另造新架构。

S5：从 S4-B 全部适用 CI 成功的准确 SHA 建立干净临时 worktree，记录 HEAD。先撤 G 活动注册、确认在途租约/代次/回调/未确认发送仅只读隔离，再删除 §4 三目录及最终白名单项。禁止在副本编造 replacement/no-op、补公共实现、改算法或降低安全断言。首先 :business:compileKotlin，再运行原适用架构、六模块测试、私聊与浏览独立黄金闭环、Freedom/OCR 双 debug APK；原正式3 golden 与 workflow 不变。原工程命令、模块、证据要求沿用 R2-08，不以 SKIPPED 代 PASS。

必须记录实际执行命令、退出码、完整编译诊断、前后引用扫描、删除 diff 与精确白名单、回归报告和产物；删除成功且无活动 G route/lease/timer/worker/producer/writer/恢复才核销 ACC-12。正向反证：注入遗留 G import/调用点、旧 G scope 许可、已删除 G 仍发 wake、G source 被 P matcher 接收，应触发原有防护；反向反证：删除 shared fingerprint、history schema、P terminal return、P/Browse golden 中有效断言，必须被现有适用门禁拒绝。出现遗漏回原 S4-B/S4-A 对应职责修正，正式 CI 通过后重建临时副本；不将删除实验提交正式分支。真实设备未执行则明确 NOT_RUN，不用 CI 替代。

## 10. 最终施工准入裁决与尚未核销事项

以下缺口仍属于原 S4-R3，不新增阶段，也不让 Codex 自行裁决：

- R2 的9个大区段 X01–X09 与部分 Bxx 尚未具备完整编译级 free-variable/callback 参数及返回契约；实际的 neutral dispatch/registration 签名、F/I/W 跨对象引用闭包、对象型 sessionComponents/profileTransaction/chatComponents 细粒度接线必须完成。此次已补具体 CE-07/08/09/10/12 反证，不能把目标职责描述当完整语义闭包。
- 原1059项已核对唯一ID，30项路径核验，但未逐项确认全部旧符号/非词面引用与目标实现；完整仓库新/间接/动态消费者尚未证明为零。尤其 shared draft 的活动硬编码 allowlist 及各 source policy 的独立禁用边界需要逐点核销。原三目录只是确定的删除集合，不等于已证明删除白名单完备。
- 原45测试/11规则已逐文件读取定位，13直接G import，混合用例/fixtures 的完整方法级删改表未闭合。不能直接删除两份 G 命名文件内可能存在的共享保护，不授权更改整个工程检测默认配置。旧 DataStore 历史兼容是否有独立读者与退役后读取实证仍待核销。
- 未建立本地 checkout，未实际运行 Gradle、CI、删除模拟；Codex 原编译日志和补丁未取得。本文件为静态证据及已确定施工范围的任务书，不是可直接交给 Codex 的无歧义最终实施授权。

**阶段状态：S4-R3 已提交定向静态反证和补充施工任务书；最终全量依赖闭合 BLOCKED，S4-A/S4-B 正式施工准入 NOT_READY，S5 NOT_RUN（本轮），原 S5 FAIL 保持。** 不得为满足流程而虚标 READY；若需继续，只补本节未核销证据，不重启 R1/R2、不增加审计阶段。
