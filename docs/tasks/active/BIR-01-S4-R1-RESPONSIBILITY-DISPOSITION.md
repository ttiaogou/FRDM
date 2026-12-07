# BIR-01 S4-R1｜剩余职责裁决（S5 阻断后的定向复审）

状态：**53_ORIGINAL_HOST_ROWS_REANCHORED / RESPONSIBILITY_DECISIONS_RECORDED / IMPLEMENTATION_NOT_AUTHORIZED**。不重新 R1/R2 全仓审计，不替代 S4-R2 逐符号签名、闭包、消费者及外部断接映射，也不替代 S4-R3 反证。唯一正式分支 PP-DEV；基线 b16e26829b93ba841fd507adabaa6d1d4942438d。与上次 S5 阻断记录 2f162f65531a2169a984ea50d34dbf8410d6af1e 比较，本次读取的新增变更为其他观测专项文档，不涉及本任务生产文件；不修改该专项。遵循 AGENTS.md、00 强制约束及冻结施工任务书，不修改生产、测试、规范、默认配置、算法、历史数据。

## 1. 事实基线及裁决原则

- Runtime：`business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt`，blob `a6d9956253bd3cb1bdb020d8251b2cf3c5c53f56`，11385 行；greeting|sayhi（不区分大小写）命中 1152 行，词面统计不是依赖边或待删除数。
- Adapter：`app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt`，blob `335ff249a7eb21f5cf44a53491383b162edba09d`；Workflow blob 86154ce0f7259e28e29561ee69de109dbd3f80eb；Flow blob c3661775ef5464a4e737019ce11c91f019f6b699；paired owner blob 61aa8975e595371c08bc193637f25b8dced1fc69。
- 依据原 HOST-SYMBOL-INDEX 的 36 个 MIXED_BRANCH_OPEN 和 17 个 COMPOSITION_OR_MIXED_BRANCH_OPEN 条目，按声明种类、名称及同名 overload 次序重定位全部 53 项。原 53 项仅是混合主干，不包含全部专属成员与外部接入。行号是本次固定 SHA 锚点。
- S=现有共享公共事务及统一入口，G=现有 receivedgreetings Flow/Controller/Executor、专属 verifier/Watcher/Workflow，P=现有私聊 owner，I=现有 integration/paired owner（仅真实双业务协调），C=组合/精确接入，H=历史兼容。S 不依赖 G 具体实现；P 不依赖 G 可变状态；G 不访问其他任务可变状态；I 不接管父事务内部流程；缺失 G 时不调度 G、未知 ID 不降级、私聊可独立继续。
- 不因名称包含 greeting 删除 S/H；不因 CI 通过或文件已移动判定职责闭合。原 B-10/B-29、租约、代次、页面指纹、手势、回执、历史 schema 不变。不得新建重复协调器、调度器、锁、状态机或空实现。

## 2. 原36项 Runtime 混合主干裁决

| 原锚 | 现锚 | 符号 | 职责裁决 |
|---:|---:|---|---|
| 740 | 767 | `onModelNoSendTerminal` | S+G+P：共同 scheduler/run/lease/pending/重检留原位；G binding 四键及当前访问判定归 Flow；P 校验保留。 |
| 776 | 803 | `onPreSendModelFailure` | S+G+P：统一回调入口及调度保留；G 当前 binding 校验、失败 lane、延期归 Flow；P 原分支保留。 |
| 1360 | 1387 | `runFullInspection` | S+G+I+P：唯一 read/classify/trace 留共同主干；G checkpoint/return hold/legacy verifier 归专属；I pairWake；P provisional retire；无重复观察。 |
| 1364 | 1391 | `runFullInspection` | S+G+I+P：唯一 read/classify/trace 留共同主干；G checkpoint/return hold/legacy verifier 归专属；I pairWake；P provisional retire；无重复观察。 |
| 1563 | 1590 | `ownedIdentityNavigationTask` | S+G+P：共同前置否决留；G pending child 与 binding 校验由父任务提供；P 两类原子访问保持。 |
| 1591 | 1618 | `waitForOwnedIdentityNavigationEvidence` | S：只读不确定页面等待，调用通用 owner，不移除 UNKNOWN 防御。 |
| 1601 | 1628 | `holdOwnedIdentityNavigationObservation` | S：保留净化 comparison source、取消 refresh/read、退避与诊断；名称中的 Greeting 不代表专属。 |
| 1791 | 1818 | `onGlobalTouchEvent` | S+G+I+P：共享 userInteractionActive、quiet task/generation 与 UserInteractionEnded 不随 G 删除；G return hold 接入、I 双样本失效、P 中断处理分离。 |
| 1890 | 1917 | `handleInspectionSnapshot` | S+G+I+P：保留共同观察主干；G 准入/详情/card/active decisions/读前/恢复/return 分支迁出；I route arbitration 与双向交接；P 原入口、私聊恢复；以 07B-1/02/主台账原顺序为准。 |
| 3875 | 3907 | `runRegionRefresh` | S+G：共同区域读取与 stale fallback 保留；G 未绑定不得 region admission 由业务 gate 提供。 |
| 3929 | 3961 | `persistTaskProgressBeforeExit` | S+G+P：共享生命周期重入与 recovery 保留；G checkpoint 存储接入；P 原 save；不产生新写权。 |
| 3973 | 4005 | `reset` | S+G+I+P：共享取消、generation、唯一 read/recovery reset 保留；G flow/verifier/watch/visit reset 迁专属；I pair reset；P 保留。 |
| 4599 | 4632 | `claimTaskOwnership` | S+G+I+P：唯一 lease 及 rollback 保留；G/P 通过各自 controller；I private recheck veto 仅配对有效时保留。 |
| 4633 | 4666 | `recoveryRouteIdForTask` | S+C：通过既有 route adapter 查询，G 注册可断接；无未知 task 降级。 |
| 4636 | 4669 | `taskIdForRecoveryRoute` | S+C：保留 P route mapping；G route/id 映射为显式注册断接。 |
| 4641 | 4674 | `recoveryRouteForTask` | S+C：共享 route selection 保留；G 具体 adapter 引用移到组合。 |
| 4877 | 4910 | `requestUnifiedPauseAndCheckpoint` | S+G+P+I：唯一 pause/checkpoint/reducer 及原顺序保留；G source/verification/持久化专属分支分离；P 原 checkpoint；I 跨业务恢复。 |
| 5093 | 5126 | `ownsTask` | S+C：唯一 lease owner 校验保持，G controller 分派由接入提供，未知任务 false。 |
| 5115 | 5148 | `releaseTaskOwnership` | S+C：保留 release 原 lease 及 rollback，不引入第二 owner；G 分派精确断接。 |
| 5216 | 5254 | `requestPageRouteObservation` | S+G+P：统一只读入口及调度保留；G 当前任务/模型失败恢复业务分支归 Flow；P 原分支保持。 |
| 5282 | 5320 | `startSelectedTaskObservation` | S+G+I+P：共享 startup 与 reset 次序；G verifier/观察接入；I cross-task reset；P 原启动。 |
| 5342 | 5380 | `completeInitialObservation` | S+G+I+P：共享 run/startup gate，G checkpoint/load/route admission 迁出；I pairing；P startup，不允许冷启动子页自动准入。 |
| 5535 | 5573 | `schedule` | S+G+I+P：统一 event 入口、共享 debounce 与 generation 保留；G watcher/触发条件由专属 owner；I pair 条件；P 原调度。 |
| 5653 | 5691 | `readVisibleMessages` | S+G+P：无参 overload 留；唯一 read request/历史/恢复门保留；G prepareRead/binding 失败重检；P 原读取。 |
| 5655 | 5693 | `readVisibleMessages` | S+G+P：无参 overload 留；唯一 read request/历史/恢复门保留；G prepareRead/binding 失败重检；P 原读取。 |
| 5754 | 5792 | `isMessageReadResultCurrent` | S+G+P：统一 run/window/visit 校验；G binding/retained 访问判定归专属；P 原读取保护。 |
| 5795 | 5833 | `sendConfirmationReadDeferredReason` | S+G+P：共同 send-read obligation；G lease/binding 专属 veto；P 原 veto。 |
| 5825 | 5863 | `sendConfirmationOcrRejectionReason` | S+G+P：共同 fresh/current/baseline checks；G 捕获时 binding 校验；P 原 observed/recovered visit。 |
| 5846 | 5884 | `sendConfirmationMessageBatchRejectionReason` | S+G+P：共同 batch/历史/新鲜性保护；G active 或 retained binding 区分；P 原验证。 |
| 5882 | 5920 | `requestPendingSendConfirmationOcr` | S+G+P：单 OCR flight 与原 callback 顺序保留；G 捕获发起时 binding 和消费；P recovered visit；禁止回调时重取绑定。 |
| 5967 | 6005 | `resolveBoundSendRead` | S+G+P：G 来源、fresh/batch binding 与 GreetingReplySource 消费归专属；P 三路保持；不能降级普通 matcher。 |
| 6398 | 6436 | `handleSendConfirmationResult` | S+G+P：共同 CONFIRMED/WAITING 处理；G confirmed durable journal/BACK、UNKNOWN 只读重检；P ledger/quota/回执保留。 |
| 6829 | 6867 | `handleMessageReadBatch` | S+G+P：共同解析/OCR/匹配/草稿接口；G read admission、bound visit、current-only draft、no-send/失败/返回消费及 lease 校验；P 原 observed/history/followup；不得整函数移动。 |
| 11291 | 11329 | `invalidateMessageReadTransaction` | S：唯一 messageReadCoordinator 取消入口，不移动或重复。 |
| 11293 | 11331 | `invalidatePendingMessageRead` | S+G+P：共同取消/代次；G retained visit 与 failure lane 清理归 Flow；P 原状态。 |
| 11307 | 11345 | `cancelMessageReadRetry` | S：唯一 messageReadCoordinator 取消入口。 |

## 3. 原17项 Adapter 混合/组合主干裁决

| 原锚 | 现锚 | 符号 | 职责裁决 |
|---:|---:|---|---|
| 185 | 280 | `Config` | S+C：共同 Adapter 配置保留；G 参数若仅 G 消费则由 G 接入，不改默认值。 |
| 195 | 290 | `config` | S+C：共同配置实例不复制；G 独占读取/构造作为接入。 |
| 268 | 319 | `sessionComponents` | S+C：同一 session/identity/lock/sample 实例；G repo/recorder/profile hookup 可断接，不能反向拥有公共事务。 |
| 315 | 392 | `pageInspectionComponents` | S+G+P：共享 readiness/窗口证据；G pending profile 通过窄只读结果；P 原优先顺序及 window id。 |
| 473 | 424 | `inspectGesturePageReadiness` | S+G：统一执行门禁及独立 browse/private search 保留；G card 精确 request/window/target/lease 证据由专属 owner，缺失仍拒绝，不取消 B-29。 |
| 640 | 613 | `inspectTopLevelSurfaceEvidence` | S：第三方招呼结构事实及 NON_CHAT/冲突拒绝永久保留，不依赖业务启用。 |
| 804 | 777 | `inspectUnifiedEntryPage` | S+G+P：公共 top-level 分类、独占 route 与私聊/浏览 child 证据；G card/profile owner proof 可断接，不能把 G 页面认作私聊。 |
| 4672 | 1703 | `attachAiPersonalVisitNavigation` | S：统一 personal visit attach、触摸失效与原租约保持；由各父事务提供访问。 |
| 4682 | 1713 | `currentAiPersonalVisit` | S+G+P：公共 lease 及单访问合并；G profile/child proof 专属；P inbox proof 保留，不反向依赖 G。 |
| 7562 | 2697 | `inspectChatPage` | S+G+P：共同 root/snapshot/OCR 与私聊 pending child 保留；G finish child、专属 list bypass、entry-position observe 归 Workflow；共享导航诊断与外部页识别留 shared。 |
| 7919 | 3029 | `requestContactIdentityCapture` | S+G+P：原 child capture 原子事务与共享锁保留；G pending/busy/current predicate 由父任务注入，非 G 按原语义；P 返回证明仍需要 shared fingerprint。 |
| 7942 | 3052 | `requestContactIdentityCapture` | S+G+P：原 child capture 原子事务与共享锁保留；G pending/busy/current predicate 由父任务注入，非 G 按原语义；P 返回证明仍需要 shared fingerprint。 |
| 8634 | 3526 | `beginSessionManagement` | S+C：共享 run/sample/identity reset 顺序；G run/profile/position reset hook 可断接。 |
| 8647 | 3540 | `beginSessionManagementAsync` | S+C：同一异步归档 callback、原非空条件；G hook 可断接。 |
| 8678 | 3572 | `finishSessionManagement` | S+C：共同归档关闭、身份 reset、锁与异常语义；G reset hook 可断接。 |
| 8684 | 3579 | `finishSessionManagementAsync` | S+C：共同 async finish 与 expected directory 保留，G hook 可断接。 |
| 9505 | 4079 | `close` | S+C：共同生命周期关闭保留；专属资源仅经显式 hook 关闭。 |

## 4. Runtime 额外专属成员、组合和交接残留（当前锚点）

以下是直接源码证实的剩余工作族，原 LEGACY 台账必须继承；不将词面命中当作编译图。R2-LEG-HOST-0702 明确要求 scheduleReceivedGreetingsRecoveryRetry 迁到 Flow 并退出原位；本次 :10950 仍完整存在。R2-LEG-HOST-0664/0666 的 startReceivedGreetingsTask / startReceivedGreetingsTaskFromConfirmedPage 仍在 Runtime :9022/:9120，真实交接段归 I，G 自身启动归 Flow。

| 当前行/符号 | 裁决与边界 |
|---|---|
| 140 receivedGreetingsPagePort、172 deferGreetingSendForManualReturn、185 onGreetingDraftConversationObserved、199 verifyGreetingPreSendModelFailure、207 onGreetingModelFailureDeferred、219/222 repos、233 greetingNoReplyCompleted、251/255 回调 | C/G：全部 G 特定依赖由组合传给 G owner；不得让 S 主干持有专属 DTO/port；保留原 callback、异常/default deny、独立 source evidence。 |
| 412–433 receivedGreetingsTaskFlow、445/447 active/return projections、604–617 recovery route、728–743 checkpoint verifier | G/C：专属 flow/watcher/verifier 组合可卸载，唯一 lease/read scheduler/recovery transaction 仍 S；route 注册/注销精确归 C；不能仅把类型改 nullable 保留具体依赖。 |
| 476–519 messageReadCoordinator、522 startupReadinessCoordinator | S+C：共享 coordinator 不复制；shouldDrainPendingSnapshot 等业务判断由当前 owner 提供；保留 timeout、结果拒绝和 trace。 |
| 896 scheduleGreetingModelFailureRecovery、963–1005 pendingGreetingDetailReturnBinding/submitGreetingDetailReturn、1006 completeConfirmedGreetingSend | G：失败 lane、在途返回、已确认发送事实及持久化/回执/BACK顺序；不迁公共 send matcher、账本或 scheduler。 |
| 1062/1071 GreetingChatEvidence/Admission、1076 inspectGreetingChatAdmission、1133 greetingBindingRejectReason、1167 greetingBoundReadPreparationRejectReason、1209 compareGreetingBindingEvidence、1222 isVerifiedRecoveredGreetingDetail、1234 ensureGreetingChatBinding | G：源/新鲜窗口/visit/contact/lease/generation 等原判定与状态；共同 identity/read 仍 S，不创建第二绑定权威。 |
| 1356/1373 requestReceivedGreetingsFallbackCheck/Snapshot、1657 waitForPendingGreetingsNavigationEvidence、3884 pauseForReceivedGreetingsPageTransition | G 业务触发/重检理由；S 唯一观察与调度；I 涉及私聊暂停的部分保留配对所有权。 |
| 1576 retainReadOnlyGreetingNavigationSource、1628 holdOwnedIdentityNavigationObservation、748/750/751 user/quiet fields、1818–1872 touch | S：共享净化快照与 quiet gate，保留原代次、取消及私聊恢复；receivedGreetingsUserActive 独立消费需 R2 精确核查，不按名称删。 |
| 1878 onSendConfirmationObservationRequested、1896 captureGreetingPreSendOutgoingKeys、1906 capturePrivatePreSendOutgoingKeys | S+G+P：共同只读发送复核意图及唯一 baseline 采集机制保留；G/P 各自 binding 与 source。 |
| 3524 tryVerifiedPrivateRecoveryToGreetingsHandoff、3691 scheduleCrossTaskGreetingsHandoffReadOnlyRetry、3715 hasPendingGreetingsReturnIntent、3722 verifyGreetingsToPrivateHandoff、3759 finishGreetingsToPrivateHandoff、3777 tryRearmSuspendedPrivateRecovery、4657 clearReceivedGreetingsOwnershipRecheckForVerifiedInboxReturn | I+G+P：I 保存跨业务双样本、pair wake/回执与顺序；G 返回证据属 G，P 自身 checkpoint/恢复仍 P；G 不存在时不启动跨业务 lane。 |
| 4000 clearRecoverySchedulesAfterRunStop、4869 rebindInterruptedVisitRoute、5133 isReceivedGreetingsRecoveryPending、5204 isVerifiedGreetingsNavigationPending、5217 pendingObservationDiagnostics、5314 preparePageSelectedStartup | S+C+G：公共生命周期/诊断/启动/统一恢复入口；G 路由、专属 schedule 与 current proof 可断接；未知 task 不映射 P。 |
| 4140/4385/4400/4468、4712/4757、5074/5106/5144/5157/5189、6077/6086、6357/6592/6785、9429/10149/10427/10986/11089/11271 | P 或 S 原有私聊流程：保留实际 P 实现及安全 gate；将 G active/probe 等跨业务否决归 I/C，禁止整方法迁 G 或删除。 |
| 7844 handleSessionListPage、8472 continueSessionListWithoutCandidate、8540 observeIncompleteUnreadRelocation、8683 handlePrivateQuotaBoundary | P+I：私聊列表/历史/原重检保持；只有实际配对启用时触发 G 转交；无 G 不阻塞 P 继续、不得假回执或 quota。 |
| 8745 handleGreetingQuotaBoundary、8782 schedulePairedContinuation、8805 scheduleGreetingListContinuation、8982 requestGreetingsAfterPrivateTraversal、9022 startReceivedGreetingsTask、9114 ConfirmedGreetingsListEvidence、9120 startReceivedGreetingsTaskFromConfirmedPage、9215 claimAndBeginReceivedGreetingsTask | I+G+S：配额与双向交接 I，G list/start/准入/精确证据 G，统一 lease S；旧 mixed host 不保留 G 决策；私聊原安全退出与 claim rollback 不变。 |
| 9265/9269 completionReturnSourceFingerprint/invalidateGreetingsCompletionReturnEvidence、9273/9277/9295 completion-return recovery/hold、9365 requestGreetingsReturn、9408 handleGreetingsReturnResult、10950 scheduleReceivedGreetingsRecoveryRetry | G+I+S：G 回退、验证、重试；I 只消费真正完成的返回/交接；S 原唯一恢复/观察/退避；原 retry 不终止任务。 |
| 11081 unreadableVisualReturnIdle、11116 tryDeferUnreadableVisualVisit、11168 logDraftReadDecision、11179 recordMessageReadFault、11226 settleMessageReadFault、11258 scheduleUnresolvedMessageTailRecheck、11311 scheduleOcrReadRecheck、11331 invalidatePendingMessageRead | S+G+P：共享故障记录/只读复核/取消机制与既有观测证据保留；G unreadable defer/visit/失败清理由 G，P 对应原 lane；中性 task/source evidence，不复制 OCR/计时。 |

## 5. Adapter 新确认的反向职责错误（不是只删 import）

| 当前源码事实 | 裁决 |
|---|---|
| Adapter :347、:3465/:3473 调用 Workflow.isReceivedGreetingsListConfirmed；Workflow :2966/:2983–2989 仅做目标包、窗口、共享 fingerprint 及二次窗口检查 | S：真实共享结构事实应由现有 shared/page owner 或中性平台观察入口提供；G 与 P 都消费；G 删除后仍能识别第三方招呼页并拒绝不安全写入。不得改算法或回退 Activity。 |
| Adapter :1499–1515 共同导航/拦截取证直接读写 Workflow.lastMomoNavigationEvidenceAtMs 并调用 recordMomoNavigationEvidence；Workflow :303–304、:395–418 同时记录右上角候选、拦截文本和开关；:4721–4722 reset | S+G：共享导航诊断及现有节流/signature 不应属于 G；共用事实、隐私、采样上限、reset 时点保留，G 专属入口/行诊断留 G。原主台账已要求共享导航取证留 shared。 |
| Adapter :401–411 直接访问 G profile stage/selected/window；:476–494 直接访问 G navigation controller/card sealed type；:814–828 G child owner；:1719–1726 P inbox 与 G profile visit | S+G+P：由 G 提供窄的 owner-current/精确 card/child evidence；统一入口和执行授权仍由原 S 权威；P 不得调用 G 具体可变状态。缺 G 不等于 card 可执行。 |
| Adapter :2711–2727 直接控制 G list bypass state；:2982–2990 直接更新 G entry position memory | G：finish identity recheck、专属 list bypass 与 position observe 均由 Workflow 自治；共享页面读取保留历史及 NON_CHAT 安全分支；仅留中性观察接入。 |
| Adapter :3059–3064 G busy 字段，:3075/:3163/:3261/:3338/:3496/:3507 直接调用 greetingIdentityChildCurrent；Workflow :3227–3229 对非 G 原 true、对 G 引用同一 anchor 且 visit current | S+G+P：共享 identity child 不依赖 G 类；父访问提供原 predicate，非 G 仍按原行为，G 严格 === anchor/visit 校验；同一共享锁/真实返回证据不可删。 |
| Adapter :3526–3592 run begin/finish/event G hook；:3783–3785 G busy；:3894–3895 sample attribution | C+G+S：hook 可断接，保持原异步/同步顺序、锁、归档唯一及历史字段；busy 仅实际 G 在途时有效；无 G recorder 不产生 G sample。 |
| Workflow :199 持有完整 MomoSocialAdapter host；多个 direct private/internal state consumer 已见上表 | G/C：不新造第二 Adapter，R2 须界定真实使用的窄能力和同一原实例；不能将 host 整体暴露为任意可写状态通道。 |

## 6. 直接外部接入裁决

- AiReplyPolicyRegistry.kt:2, resolve 分支：C，G 注册与 import 是明确断接；未知 task ID 仍 null，不回退私聊。
- AppCompositionRoot.kt（blob 298e23f97a76cca4dd6786752bd2e1a47c4121a8）:2–6/51–52 专属引用，:134 fingerprint route，:221 G recovery repo，:983 G page port，:1078 G draft callback，:1135 G failure callback，:1202/1204 repos，:1302 stop clear。均按 C/G 具体组合断接；中性 draft source hash、共享历史读取/诊断不删。其余 callback、launch、store、授权、测试、工程规则依据原20类 manifest 在 R2 逐点核验。
- AiReplyTaskOwnership.kt 已持有 pairWake、quota、handoff receipt、suspendedPrivateRecovery、probe/recheck 等状态；I 继续唯一配对协调，P 自身 traversal/checkpoint 仍 P。G 退役后禁用其 active 接入而非移除私聊单独可运行的状态或计数；是否有真实其他消费者逐点在 R2 确定。
- H：旧 task-id、旧 archive/schema、历史 hash、历史 receipt/checkpoint 解码不等于活动依赖，保留原历史读取和隐私边界；不可恢复已经退役的 G 操作或伪造成功。无 G 的第三方页面仍可能出现，保留 shared fingerprint/误写拒绝。

## 7. 本阶段结果及边界

53/53 原混合宿主条目重新锚定并裁决；另外列出当前专属/配对成员族、Adapter 反向依赖及组合入口。原 30 个专属目标的迁移成果不重新施工，实际是否仍存在未闭合消费者在 R2 核对；S1–S3 成果保留。原 1059 条退役台账不整体改写、不虚标完成；原有 20 类 manifest 不是逐符号删除白名单。

本阶段使用 GitHub 授权只读接口逐文件取源，未建立本地 checkout，未获取 Codex /tmp 模拟 patch/原始日志，未独立复现 442/381 诊断，未运行构建/CI/真机。53 个锚点是静态声明定位，非编译器 AST 或全仓调用图；额外成员是按职责族组织的已确认证据，不宣称间接调用完全闭合。原 07B 合同继续有效，本补充仅裁决现行职责。下一步 S4-R2 必须将本表和旧 LEGACY/07B 合并为实际迁移、闭包输入输出、状态所有权、消费者、原位退役、精确断接逐符号清单；S4-R3 再反证及补施工任务书。不新增审计阶段，不授权 Codex 在此阶段施工。
