# BIR-01｜收到的招呼业务独立性与可退役性审计

审计结果：**审计范围文件已覆盖；业务语义审计完成到明确对象；后续施工尚未就绪（BLOCKED_FOR_IMPLEMENTATION_AUTHORIZATION_AND_SEAM_CLOSURE）**。本报告及台账基于远端目标树，不包含生产代码修改。

## 1. 基线与边界

- 仓库：`ttiaogou/FRDM`；远端：`https://github.com/ttiaogou/FRDM.git`
- 唯一审计分支：`PP-DEV`
- 远端 HEAD / 审计基线：`c429d26454ea21da15fa17910cb18d648de5ee0c`（`HTA B-41: migrate input origin ledger diagnostics to typed events`）
- 树：通过 `git ls-tree -r c429d26454ea21da15fa17910cb18d648de5ee0c` 对该提交树盘点。审计开始时本地 `PP-DEV` 为 `cebb5bfdbd9470caa7d072a476587f58c5237adb`；远端随后前进一个提交到 `c429d26454ea21da15fa17910cb18d648de5ee0c`。该差异仅修改 `AppCompositionRoot` 输入诊断回调、`InputOriginClassifier`、测试及 HTA 记录，没有改招呼业务符号；因此用远端树增量核验后冻结基线。未移动本地分支指针。
- 本地工作区初始干净；最终复核列于交付消息。没有生产代码、测试或配置被修改。
- 生产文件纳入数：**456** 个 `src/main` 跟踪文件（Kotlin 434、XML 15、AIDL 4、PNG 2、JSON 1）；模块：`app=229, business=120, core=59, gesture=21, ocr-plugin-api=11, ocr-plugin=16`。历史 HTA inventory 为旧基线，仅作导航，本次按远端 Git tree 重建。第三方库与生成产物不在项目自有 `src/main` 跟踪集内，未做依赖源码审计；项目侧调用及配置合同已核查。
- 词面反向索引命中生产文件 105 个；另外 351 个生产文件无直接招呼/SayHi/task-id 词面命中。此数字是覆盖辅助，不是语义正确率。每个生产文件均有路径、blob SHA、词面证据/无命中状态及裁决列，见 [覆盖台账](BIR-01-RECEIVED-GREETINGS-COVERAGE.tsv)。相关测试/检测/工作流/治理合同索引见 [非生产合同索引](BIR-01-RELATED-NONPROD.tsv)（131 条路径记录）。台账明确标注无命中不等于无间接调用。
- 规范阅读：`AGENTS.md`、`docs/agent/parts/00–15`、`docs/ARCHITECTURE.md`、`docs/ARCHITECTURE-CONTRACTS-3.0.md`、架构治理与业务回归保护规范、职责归属表、审计登记/检查点/核销索引、HTA 施工计划/检查点/覆盖材料，以及招呼黄金闭环和设备行为约定。规则及治理文件按其实际状态使用；历史审计/HTA 结论不替代本 HEAD 源码事实。

## 2. 总体裁决

1. **已证实**：收到的招呼是一个独立业务事务，具备专属业务控制器、Momo 遍历 ledger、发送/返回 journal、页面识别和恢复适配；但目前这些专属职责分布在 `business/features/aireply`、`app/adapters/social/momo`、`app/data/social/momo`、`AppCompositionRoot` 与统一 Runtime。物理独立性不足。
2. **已证实**：`AiReplyObservationRuntime.kt` 和 `MomoSocialAdapter.kt` 是大体量混合入口。Runtime 内私聊和招呼交接、读取/OCR、草稿/发送确认、恢复、配额及列表返回分支交织；Momo adapter 同时承载私聊、媒体、招呼及其他页面执行。不得整文件移动/删除。
3. **已证实**：`ChatPagePort.kt` 将招呼识别、遍历、身份、发送 receipt、无发送/延期、安全返回和检查点 API 与共享聊天接口放在一起；它是明确退役接缝，但属于共享接口合同。
4. **已证实**：`AiReplyDraftCoordinator`、`AiReplyTaskOwnership`、`ChatMessageReadCoordinator` 与身份解析器包含招呼特例，但权威事务也被私聊共用；保留唯一公共实现，只移除/隔离招呼分支，不复制公共机制。
5. **合理保留**：TaskCoordinator/lease、UiWriteAuthorization、统一恢复/页面观察、手势和节点读取、ContactIdentityManager、历史 reply repository、诊断/归档等是共享能力；不因调用招呼而变成招呼专属。
6. **施工阻塞**：本轮仅授权审计；产品要完整移除招呼业务仍需后续明确施工授权。除此之外，动态注册、混合 Runtime/Port 的精确符号切断和历史数据保留/清除策略必须在实施前冻结，详见第 9 节。

## 3. 收到的招呼实际流程（正向链路）

```text
普通私聊遍历到切片边界/用户已打开招呼页
  → Runtime 检查双任务 lease、没有未决发送/手势/页面切换
  → 通过 ChatPagePort capability 探测招呼入口，必要时保存私聊检查点
  → Momo adapter 按当前普通消息页证据定位“收到的招呼”入口，搜索/点击均要求新页面证据
  → 确认招呼列表指纹；适配器单步遍历列表，稳定识别行与 unread/source
  → 头像身份子事务（平台 ID/资料页/返回复核）绑定 row hash + contact identity + window + run generation
  → 仅读当前招呼详情消息（Greeting policy 禁止历史补读），必要时 OCR；Runtime 再核对绑定和 lease
  → AI 请求和共享 DraftCoordinator；招呼源、task ID、request key 与现有 send journal 绑定
  → 只有平台消息证据/持久 receipt 确认才计一次；无发送终态或可延期项没有 receipt
  → 发送确认先持久化 ReceivedGreetingsSendReturnJournal，保存最终会话样本，再执行安全 BACK
  → 新鲜招呼列表双样本/指纹确认，MomoSayHi ledger 写 verified-return receipt
  → 任务拥有者消费确认收据；达到两条真实确认切片才请求安全返回普通消息页
  → 私聊列表返回验证、恢复原私聊 cursor/lease，并继续私聊
```

主要源码节点（行号均来自远端 `c429d26454ea21da15fa17910cb18d648de5ee0c`）：

- `business/.../ReceivedGreetingsTaskController.kt:9`：`IDLE/ACTIVE/RETURN_PENDING/RETURN_REQUESTED/INBOX_CONFIRMED/SUSPENDED` 生命周期及 lease handoff；恢复挂起不清空 durable checkpoint。
- `ReceivedGreetingsTaskFlowController.kt:42` 与 `ReceivedGreetingsTaskExecutor.kt:16`：业务流程状态/绑定 + lease-gated adapter 单步执行；前者持有 greeting visit/send confirmation，后者只转译 PagePort evidence。
- `AiReplyObservationRuntime.kt:8984–9215`：启动、确认页准入、claim lease、私聊→招呼交接；`:9228–9395`：完成返回事务；`:8707–8782`：已确认 quota 边界与 list continuation。文件其余位置含读/OCR/草稿/发送/恢复/取消的密集 greeting guard。
- `MomoSayHiAccessibilityInspector.kt`：招呼列表/卡片页结构识别及 row evidence；`MomoSayHiTraversalState.kt:15`：去重、defer/retry、遍历方向/viewport、运行期 receipt 与 durable cursor。
- `ReceivedGreetingsSendReturnJournal.kt` + `ReceivedGreetingsSendReturnDataStore.kt`：发送确认及返回确认的持久化；持久化失败不允许 BACK；不等于普通消息的共享 reply ledger。
- `ReceivedGreetingsCheckpointVerification.kt` 与 `ReceivedGreetingsRecoveryCheckpointAdapter.kt`：接入既有恢复契约，按 generation、package、页面指纹及稳定样本验证；不是新建恢复中心。
- `ReceivedGreetingsPolicy.kt`：招呼使用当前上下文并禁止历史消息回补；`AiReplyPolicyRegistry.kt` 显式注册。
- `AppCompositionRoot.kt:128–131, 199, 215, 410–439, 565, 829, 1014, 1069, 1187–1189, 1287`：页面 route、Task ID/RunMode/scope、存储、事件观察、policy、Adapter 与恢复注入。

### 异常、恢复、取消与交接

- 导航未知/页面不稳定：adapter 不把 gesture 回调当页面完成；Runtime 保持任务与检查点，走现有 `PageObservationCoordinator` / `RecoveryScheduler`、`PageRecoveryVerificationGate` 和 greeting checkpoint verifier。恢复必须重新取证，不复用旧节点或窗口证据。
- 身份或 OCR 不完整：绑定拒绝/保持待恢复，不读取不属于当前行的消息、不计数；短暂详情进入由身份子事务回退/重新验证。
- 模型失败/无回复：共用模型/草稿 transaction；Greeting model failure 只能在当前 lease、durable retryable 请求、无发送 segment 和新鲜空输入框等前置条件下 defer，再 safe BACK；不产生 send receipt、不标记 row 完成。合法 `MODEL_NO_SEND_TERMINAL` 仍存在。
- 发送结果未知：共享 draft/send recovery 只读核验历史发送；禁止盲目重发。招呼 journal、消息段 receipt 与会话绑定均要相符。
- 手动打开招呼列表：只读识别并稳定确认后才允许 begin；不是跳过 lease 的入口。
- 两个已确认 send return receipts 达到切片额度时才请求 safe return；普通已读/列表遍历到尾并不等同该 quota。
- 用户停止/服务断连/进程重启走现有运行生命周期与 checkpoint restore；临时 binding/窗口/Android 节点必须失效；持久 traversal cursor/未决发送 journal 保留给既有恢复路径。
- 完整业务设备闭环有历史设备材料，但本次没有真机；远端 HEAD 当前端到端真机验证 **NOT_RUN**，静态阅读不能替代。

## 4. 反向归属与混合对象裁决

### 4.1 GREETINGS_ONLY — 可归入业务专属目标目录

**business 流程层**（当前 `business/src/main/kotlin/com/freedom/features/aireply/` 根目录）:

`ReceivedGreetingsTaskController.kt`, `ReceivedGreetingsTaskFlowController.kt`, `ReceivedGreetingsTaskExecutor.kt`, `ReceivedGreetingsChatEvidence.kt`, `ReceivedGreetingsCheckpointVerification.kt`, `ReceivedGreetingsPageArrivalWatcher.kt`, `ReceivedGreetingsRecoveryCheckpointAdapter.kt`, `ReceivedGreetingsRecoveryRouteAdapter.kt`, `MomoReceivedGreetingsPageRecognizer.kt`; policy 中 `policy/ReceivedGreetingsPolicy.kt`; ports 中 `MomoSayHiTraversalCheckpointRepository.kt`, `ReceivedGreetingsSendReturnJournal.kt`。

**Momo 专属平台层**（当前 `app/.../adapters/social/momo/`）:

`MomoReceivedGreetingsAdmissionDiagnostic.kt`, `MomoReceivedGreetingsEntryPositionMemory.kt`, `MomoReceivedGreetingsEntrySearchController.kt`, `MomoReceivedGreetingsEntryTapPolicy.kt`, `MomoSayHiAccessibilityInspector.kt`, `MomoSayHiActiveCardResolver.kt`, `MomoSayHiAutonomousBrowseController.kt`, `MomoSayHiAvatarTargetPolicy.kt`, `MomoSayHiCardListTapPolicy.kt`, `MomoSayHiIdentityFingerprintPolicy.kt`, `MomoSayHiListReturnConfirmationPolicy.kt`, `MomoSayHiListSnapshotCoordinator.kt`, `MomoSayHiListSnapshotRecoveryPolicy.kt`, `MomoSayHiNavigationEvidenceInspector.kt`, `MomoSayHiNavigationFlowController.kt`, `MomoSayHiNicknameClickHitPolicy.kt`, `MomoSayHiPlatformIdentityParser.kt`, `MomoSayHiProfile.kt`, `MomoSayHiProfileDeferredRetryGate.kt`, `MomoSayHiProfileScrollPolicy.kt`, `MomoSayHiRowClickHitPolicy.kt`, `MomoSayHiRunGenerationGuard.kt`, `MomoSayHiTapReadinessPolicy.kt`, `MomoSayHiTraversalCheckpointStore.kt`, `MomoSayHiTraversalState.kt`。

**data 层**：`app/src/main/java/com/freedom/data/social/momo/MomoSayHiTraversalCheckpointDataStore.kt`, `ReceivedGreetingsSendReturnDataStore.kt`。

对每个文件/路径的当前 blob SHA、直接证据行号及具体落点参见 TSV。该“专属”结论仅针对这些源符号及职责，不表示整个父文件（例如 Momo adapter）可以迁移。

### 4.2 MIXED / COMPOSITION — 必须原位切分，不可整文件搬移

- `AiReplyObservationRuntime.kt`：同时编排 private 和 greetings：task select、页面探测、OCR/消息读取、身份绑定、模型失败 lane、草稿、发送收据、列表返回、恢复 route、配额切换、reset/stop。需要按招呼相关字段、回调、分支和运行时入口清单逐个移除/重定向；私聊 checkpoint、task lease、共享观察和私聊默认流程留存。该文件 11k+ 行，词面命中覆盖大量 scattered guards；目前未建立编译器级全调用图，需实施阶段以 IDE/编译引用再核。
- `MomoSocialAdapter.kt`：招呼 list/card/identity/detail/return 约 40 组平台动作与 helper，但同一文件还处理私聊 follow-up、图片发送、消息拦截、普通消息页及导航。按 greeting members/sayHi transaction/fields 移至 Momo 专属子目录；共用 Accessibility、手势、`ContactIdentityManager`、统一 page snapshot 保留原位。
- `ChatPagePort.kt`：混入 `ReceivedGreetingsTraversalStatus`, `ReceivedGreetingsBackResult`, `ReceivedGreetingsPageArrivalStatus` 以及 entry/capability/identity/send/no-send/defer/return/checkpoint 等一组 greeting 专属 API（大致行 10–290）；由 Momo adapter 和测试替身消费。其退役需要先迁移/拆分接口并复核所有实现，不允许直接删除方法再让默认值“兜底成功”。
- `AiReplyDraftCoordinator.kt`：共享可靠发送事务中存在 greeting source、无回复终态、current task routing、历史发送恢复、Greeting pre-send failure/defer 等条件；事务与 private 公共，必须保留一个权威 coordinator 并只去掉 greeting 分支。
- `AiReplyTaskOwnership.kt`：private 与 greetings paired quota/lease/handoff 同一 owner；删除 greeting 时保留 private quota、TaskCoordinator 授权与租约；不能搬出第二个 ownership manager。
- `ChatMessageReadCoordinator.kt`：私聊与招呼各自模型失败 retry lane；招呼 lane 删除后保留私聊 lane及generation隔离。
- `AiReplyPolicyRegistry.kt` / `AiReplyTaskPolicyDefaults.kt` / `AiReplyModeRuntimeAdapter.kt`：显式策略/入口接线；删除 greeting case，保留 private entry/policy。
- `MomoSocialAdapterComponents.kt`, `MomoPageInspector.kt`, `MomoGesturePageReadinessInspector.kt`, `MomoNavigationController.kt`, `MomoPopupCandidatePolicy.kt` / `MomoPopupInspector.kt`, `MomoChatListSessionExtractor.kt` / `Policy.kt`, `MomoChatPageModels.kt`, `MomoWindowPageFingerprint.kt`：包含招呼 page fingerprints、unread classification、entry/card bounds、one-shot profile scroll/nav/safe BACK 规则，但各自实现平台通用或私聊/其他页面证据；仅迁移纯招呼规则与 wiring。
- `MomoAvatarClickTransactionState.kt`, `MomoDraftTransactionController.kt`, `MomoConversationFilterEvidenceParser.kt`, `MomoImageSendTransactionController.kt`：命名/注释提及招呼或复用 MomoSayHi 的 identity/return policy；必须核清正反消费者后保留共享事务，禁止基于关键词归类为 greet-only。
- `ContactIdentityManager.kt` / `ContactHistoryResolver.kt`：身份解析权威与历史访问是共享能力；仅移除 greeting 的 current-context/no-history 请求策略。
- `AppCompositionRoot.kt`, `RunSessionCoordinator.kt`, `TaskLaunchParameters.kt`：显式 route、task id、capability/scope、注入和 lifecycle composition。保留通用装配机制，删除 greeting registrations.

### 4.3 SHARED_CAPABILITY / 统一观测 / 工程合同

- `UiWriteAuthorization`、`AndroidAccessibilityGateway` 中 `AI_REPLY_RECEIVED_GREETINGS` / `VERIFIED_GREETING_COMPOSER` 属共享最终写入授权的枚举映射。业务退役时移除无消费者的 greeting 案例，但保留 task lease/current-generation/fresh-page/operation-authority checks；不能放宽授权。
- `RecoveryScheduler`, `UnifiedRecoveryTransactionManager`, `PageObservationCoordinator` 等是现有共享恢复与页面观察能力。招呼 route/adapter可撤销，通用调度器不删除、不复制。
- `RunDiagnosticsManager`, `RunEventRollingStore`, `RunIncidentEvidenceStore`, `RunIncidentAiExport`, `RunDiagnosticEventJsonCodec` 及 core `RunDiagnosticsModels`, `RunIncidentEvidencePolicy`, budget policies 等识别/投影 greeting task ID / diagnostic events；活动事件 producer/allowlist可减，历史读取/ZIP兼容须继续识别旧任务记录。
- `MomoChatSampleMetadataStore` / `MomoChatSessionSampleStore` 记录招呼页/身份/会话样本，是共享导出归档的字段投影。已有 ZIP/JSONL 或用户证据不得因业务退役被默认删除。
- 手势引擎、节点快照、窗口指纹、OCR、Gradle模块依赖本身属共享能力；对本业务只有明确 adapter request/authorization scope 关联，不存在新增“招呼专用手势/恢复模块”的理由。

## 5. 测试、架构与工程合同

已定位相关测试（源码合同/组件正反例；本次均未执行）：

- `business/.../ReceivedGreetingsGoldenClosureTest.kt`：private→greeting→private handoff、真实 receipt 计数、safe BACK、durable journal、persistence failure、checkpoint restore、route identity、double-snapshot、generation/lease negatives、model no-send/defer。
- `app/.../MomoReceivedGreetingsProtectionTest.kt`：Momo fingerprint/list/card 行级识别、entry tap、候选排除、identity/avatar/profile/return、traversal cursor/defer/retry/serialization/generation、错误目标阻断。
- `AiReplyObservationRuntimeProtectionTest.kt`：paired quota、task handoff、current identity/no-history、OCR/send binding、unconfirmed send、private cursor/resume。
- `AiReplyDecisionAndDraftProtectionTest.kt`：模型/source association、send receipt / segment/recovery/no-resend、no-send terminal。
- 还须保留/重新映射 `BusinessTaskAuthorityProtectionTest`, `BusinessRecoveryAdmissionProtectionTest`, `BusinessPageObservationProtectionTest`, `BusinessMessageSessionProtectionTest`, `PrivateMessagesGoldenClosureTest`, `MomoIdentityProfileRecoveryTest`, `MomoPageObservationProtectionTest`, `MomoPrivateFollowUpRecoveryTest`, `AppEntryAuthorityProtectionTest`, `RunSessionLifecycleProtectionTest`, `RunDiagnosticsStabilityTest`, `ReplyLedgerPersistenceTest`, `RuntimeAuthorizationProtectionTest`, `RuntimePageObservationTest`, `GestureRuntimeProtectionTest`。
- `tools/architecture/test_responsibility_ownership.py`, `test_ai_boundaries.py`, `test_entry_authorization.py`, `test_lifecycle_recovery.py`, `test_page_observation.py`, `test_gesture_safety.py`, `test_observability.py`, `verify_business_results.py`, `business_capability_evidence.json`, `pp_r00_freeze.json`, `pp_r01_contracts.json` 包含黄金闭环数量、业务依赖、task branch、页面与授权保护。
- `verify_business_results.py` 当前要求 private/greetings/browse 三条黄金闭环。退役不是简单删“greetings”行：未来必须由业务所有者明确确认产品仍支持的闭环集合，再保持其他正/负向门禁的独立失败边界。不能通过放宽或跳过来让检测变绿。
- `.github/workflows/export-pp-source-txt.yml` 逐项列出 Momo 源文件/导出清单，招呼 helper 退役后需同步更新。
- tracked XML/Manifest/AIDL/Gradle/资源共核对相关词面：未发现招呼专属 Android manifest 组件、AIDL、Android String/Drawable resource 或独立 Gradle source set。入口为应用运行时动态 route/task/policy 注册。资源/静态配置仍由全量 TSV 收录。
- 历史证据指出 greeting 与 private 配额交替；合法无发送终态、defer 不记 receipt、双样本 list return 是业务保护，不能误当“遗留代码”。

## 6. 目标物理目录（不新建 Gradle module）

```text
business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/
  ReceivedGreetingsTaskController.kt
  ReceivedGreetingsTaskFlowController.kt
  ReceivedGreetingsTaskExecutor.kt
  ReceivedGreetingsChatEvidence.kt
  ReceivedGreetingsCheckpointVerification.kt
  ReceivedGreetingsPageArrivalWatcher.kt
  ReceivedGreetingsRecoveryCheckpointAdapter.kt
  ReceivedGreetingsRecoveryRouteAdapter.kt
  MomoReceivedGreetingsPageRecognizer.kt  # 仅为现有函数注入薄壳；迁移需校验模块依赖方向
  policy/ReceivedGreetingsPolicy.kt
  ports/ReceivedGreetingsPagePort.kt       # 只有批准 ChatPagePort API 接缝拆分后才新增

app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/
  MomoReceivedGreetings*.kt
  MomoSayHi*.kt
  (MomoSocialAdapter 的招呼专属事务/检测/状态成员拆出；其余方法留在原 adapter)

app/src/main/java/com/freedom/data/social/momo/receivedgreetings/
  MomoSayHiTraversalCheckpointDataStore.kt
  ReceivedGreetingsSendReturnDataStore.kt
```

保留原位的共享宿主：`AiReplyObservationRuntime`（仅私聊/全局编排）、`AiReplyTaskOwnership`（共享 lease/private quota）、`ChatMessageReadCoordinator`（私聊 lane）、`AiReplyDraftCoordinator`（私聊发送/确认）、`ChatPagePort` 其余通用接口、`MomoSocialAdapter` 普通聊天能力、`AppCompositionRoot`、`RunSessionCoordinator`、`UiWriteAuthorization`、统一恢复/观测、数据仓库与导出读取器。

> 因模块依赖方向冻结，不提议新 Gradle 模块或公共架构层。目录分散于 business/app adapter/app data 是现有模块边界导致的合理物理分区；上述路径清单应由架构检测校验。真正的“可退役”边界为专属路径集 + 显式接入点清单，而非单一 repo 根目录。

## 7. 逐项迁移/退役施工清单

| ID | 当前路径/对象 | 目标/动作 | 依赖影响 / 保护 | 必要验证 |
|---|---|---|---|---|
| BIR-M01 | business `ReceivedGreetings*.kt`, `ReceivedGreetingsChatEvidence.kt`, `MomoReceivedGreetingsPageRecognizer.kt` | move 到 `features/aireply/receivedgreetings/`；文件内部行为保持 | Runtime、AppCompositionRoot imports；page witness 仍来自共享观察器 | 编译、Golden closure、recovery negatives |
| BIR-M02 | business `policy/ReceivedGreetingsPolicy.kt` | move 到 greet `policy/` | Registry 仅引用此策略；私聊策略不变 | no-history / private policy negatives |
| BIR-M03 | business ports journal/checkpoint repos | 迁入 greet port 子目录或保留公共 port package但列入专属清单 | app data 实现、Runtime 注入；不能复制公共 reply repository | 双 store/restart/failure tests |
| BIR-M04 | app `MomoSayHi*.kt`, `MomoReceivedGreetings*.kt` | move greeting-only classes到 adapter子目录 | `MomoSocialAdapter` / component assembler / tests / source export workflow imports | all Momo row/page/action negative tests |
| BIR-M05 | app data `MomoSayHiTraversalCheckpointDataStore`, `ReceivedGreetingsSendReturnDataStore` | move到 greet data 子目录 | serialization key/schema不变；不能默认删既有数据 | restore, expiry, failed commit, duplicate receipt |
| BIR-M06 | `MomoSocialAdapter.kt` / `MomoSocialAdapterComponents.kt` | 仅拆出 greeting fields/transactions/branch/helper，保留私聊、图片、拦截和 shared identity | 很多方法共享 monitor/gesture/page sample，不能以新 adapter 并行 | adapter ownership、late callback、other flows |
| BIR-M07 | `AiReplyObservationRuntime.kt` | 清掉 greet fields/probes/callbacks/branch/state and task-start/handoff code；保留 private message traversal and shared runtime | 改动影响私聊读/模型/发送/恢复。按完整分支清单原位施工；不得新 orchestrator | private golden + greet removal test proving no greet route + failed branch injections |
| BIR-M08 | `ChatPagePort.kt` | 在未来授权后抽离 greeting-only API；当前默认方法不是可忽略 dead code | 只有 Momo adapter 实际支持；测试替身及所有 callers；保留共用聊天 API | all implementor compile + no fake-positive defaults + architecture direction |
| BIR-M09 | `AiReplyDraftCoordinator.kt` | 删除 greetingSource/route/no-reply/defer/historical restore branches | send ledger/repository/API is shared; don't fork/replace | private segment/no resend/no send terminal receipt recovery |
| BIR-M10 | `AiReplyTaskOwnership.kt`, `ChatMessageReadCoordinator.kt` | remove paired greeting quota/handoff lane only | retain TaskCoordinator lease, privateQuota and private retry lane | ownership + retry lane isolation + repeated receipt negatives |
| BIR-M11 | `AiReplyPolicyRegistry`, `AiReplyTaskPolicyDefaults`, `AiReplyModeRuntimeAdapter`, `TaskLaunchParameters`, `RunSessionCoordinator`, `AppCompositionRoot` | remove greeting task ID, route, mode/scope, start URI, callbacks, dependency construction | generic RunSession and all non-greeting registrations stay | app entry/lifecycle, private route selection, recovery teardown |
| BIR-M12 | `UiWriteAuthorization`, `AndroidAccessibilityGateway`, Momo action scopes | remove greeting-specific scope/branch after no callers | retain common auth/gesture final gate, no bypass | negative unauthorized write injection |
| BIR-M13 | greeting recovery adapter/verifier + AppCompositionRoot schedules | detach greeting route and stored schedule from existing shared recovery system; do not touch generic scheduler | no sourceTaskId dangling, no stale scheduled callback; preserve private recovery | process/service restore isolation and late callback negative |
| BIR-M14 | `RunDiagnosticsManager`/stores/export/codecs + Momo sample stores/models | stop producing active greeting records and remove active routing; preserve historical decode/export fields where compatibility requires | ZIP, older archives, sample metadata; data deletion requires retention/migration decision | historical archive read/export + missing/legacy records |
| BIR-M15 | `tools/architecture/*`, `business_capability_evidence.json`, tests, `.github/workflows/export-pp-source-txt.yml` | revise ownership list and expected active golden closures only under product scope approval; keep failure-boundary checks | don't delete effective tests without equivalent negative contract | source guard mutation negatives + CI |
| BIR-M16 | local/durable greeting checkpoint, row hashes, send/return receipts, scheduled recovery key | keep/read/expire or explicit versioned purge? Requires independent data-retention decision; no automatic purge authorized here | removing store object does not erase preferences/files | migration/retention/backup/restore validation |

## 8. 假设完整移除招呼业务的退役清单及实验

### 退役候选清单

- 业务路径：第 4.1 节 business 专属文件/策略/repos；Runtime greeting branches/state/timers/page route/checkpoint callbacks；Greeting-specific task model, policy and ports.
- 平台路径：第 4.1 节 Momo 专属 inspector/state/navigation/profile/entry policies；`MomoSocialAdapter` greeting methods/fields；`MomoSocialAdapterComponents` constructors/injection；`MomoSayHi` workflow helper references.
- 数据路径：MomoSayHi traversal checkpoint serialization/store、send/return journal repository/store、新增 recovery schedule persistence key；旧记录是否清除未授权，默认必须保留兼容或单独数据策略。
- 接入：AppCompositionRoot `ENTRY:AI_REPLY_RECEIVED_GREETINGS`, taskId→RunMode mapping, page fingerprint route, policy registry, callback/schedule/store injection, task scope; RunSessionCoordinator task whitelist; TaskLaunchParameters and runtime adapter; UiWriteAuthorization `AI_GREETINGS` and gateway composer scope.
- 观测与资源：活动 greeting-specific sample/event producer、task routing、allowlist; legacy Run ZIP/JSON/JSONL decode remain if external evidence/archive compatibility exists. No manifest/AIDL/strings/Gradle module resource was found.
- 测试合同：greeting golden tests and Momo protection tests may be retired only if product explicitly accepts removal; shared/private tests and independent authorization/recovery/gesture/security tests remain. `verify_business_results.py` 3-closure contract and ownership graph must be updated without reducing unrelated guard strength.
- 在途 lifecycle: stop new entry claims first; active greeting task leases/queued callbacks/recovery retries must be invalidated with existing generation/cancellation contracts; outstanding send-unknown state must be read-only reconciled (never resend) before any durable data cleanup; safe list return or user stop must not release another task’s lease; adapter/service destruction releases transient node/window references.

### 隔离工作区移除实验（未来授权后）

1. Create isolated worktree at exact authorized PP-DEV implementation base; snapshot compile/test baseline before deletion. Do not touch branch during audit.
2. Capture file manifest for §4.1 paths, all `AI_REPLY_RECEIVED_GREETINGS`, `RECEIVED_GREETINGS`, `SayHi`, greeting scope registrations, and artifact store keys. Add temporary fail-on-reference checks outside committed tree.
3. Disable only greeting entry admission under an experiment flag? **Not recommended as final removal evidence**; it leaves dead implementation. Use a scratch branch/worktree and physically remove only the authorized inventory plus exact split symbols, then update wiring/guards atomically. Keep baseline variant available to compare.
4. Build all affected modules and app/plugin APKs; run greeting-independent private messages and browse golden suites, authorization/recovery/page/gesture/draft/observability/diagnostic/legacy archive tests. Inject unresolved greeting task ID, late callback, old recovery schedule, persisted unknown send, and stale lease; each must be rejected or safely read-only handled. Run source-reference scanner and architecture checks proving no active entry/route/task/scope/callback remains.
5. Verify legacy durable data read/expiry policy, old exported ZIP/JSONL import and no accidental deletion. Run CI; true device run verifies private/browse closures and absence of greeting admission only after user approves product removal. Device NOT_RUN otherwise.
6. Acceptance: remaining app compiles without greeting implementation; private/browse closures pass; no duplicate/shared capability; no active greeting dynamic route or writes; historical evidence/data contract settled; tests/guards still independently catch unauthorized mutation. If any other-business file needs a behavior change rather than a greeting seam removal, stop and seek separate scope authorization.

## 9. 未决 / 风险 / 施工准入

### 已证实问题

- 专属业务职责未按目录隔离，专属 code/records 在多个 module/package。
- Runtime、Momo adapter、ChatPagePort、draft coordinator 和装配点均有业务混合。
- 运行时配置/诊断/恢复均由显式动态 task ID 关联；无单独 manifest/Gradle gate。

### 合理保留

- TaskCoordinator lease/UiWriteAuthorization/恢复与 page observer、统一 gesture/node/OCR、身份解析、回复发送 journal 和诊断 archive 的通用实现。
- 历史 HTA/设备验收文档和旧事件 schema 作为审计/兼容证据，不是运行中的第二条业务链；不在本次退役。

### 待核实/不作死代码宣告

- 当前 runtime/app adapter 的全量编译器调用图与每个 test fixture 的实现清单未在审计中执行（本任务只读源审计，不跑编译）。大文件 method-level 正/反调用清单见台账命中路径，实际 API/source refs须在施工分批时用 IDE/编译器复核。
- 所有老版本/外部消费者对 ChatPagePort 是否存在跨仓依赖；默认按潜在公共合同保留。
- 旧 checkpoint/journal 文件、任务数据保留期/删除方案；未有独立授权，不能 purge。
- 诊断 export 对旧 greeting events 的历史消费兼容范围；维持 decode 是安全默认值。
- 没有对本 HEAD 运行测试/CI，也没有真机验证。

### 施工结论

审计资料可供审查，但**不可将当前 HEAD 标记为已经可直接开始目录搬迁/退役**：需要未来明确业务移除授权，并先冻结接口拆分方案、兼容数据政策及 Runtime/Adapter 的逐符号删除清单。若后续授权只包含物理分组，不包含业务下线，则只执行 BIR-M01–M06 的受限迁移；不得进行 BIR-M07–M16 的退役/合同变更。

## 10. 反向复核和计数

- 全量 Git tree `src/main` tracked inventory：456/456 已登记；按文件列表生成，不使用旧 HTA 行数。
- 生产源码词面 hit：105 files；每个 hit 已按业务/共享组写出，无法从词面判定的标记 MIXED/UNRESOLVED。
- 无直接词面 hit：351 files；均登记为 inventory reviewed only，未伪称人工阅读了全部符号或编译器级证明不存在间接调用。
- 静态目录/依赖核查：见 §1/§5；无资源、Manifest、AIDL 或 Gradle greeting-only entries。
- 明确的 dynamic registrations / task IDs / reflection/serialization: 已核查 AppCompositionRoot、RunSessionCoordinator、TaskLaunchParameters、task/policy registry、UiWriteAuthorization、recovery stores、sample/receipt stores；未发现独立 Java reflection / AIDL registration path。字符串路由证据见台账和 §4。
- 未审到的第三方内部、生成代码、真机版本差异明确排除；项目自有接口/注册 contracts 已列在 §5/§7。
- 审计与验证状态分离：source inventory 完成；相关对象的静态职责裁决完成/混合项显式分解；build/tests/CI/device = NOT_RUN；未来施工准入 BLOCKED（授权及上述合同未决）。
