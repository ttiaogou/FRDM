# BIR-01-R2-04｜公共消息读取、OCR 与会话事务设计

状态：DESIGN_SCOPED_COMPLETE / NOT_FOR_IMPLEMENTATION。源码锚点 PP-DEV `419f6dcf59771e199bf446cb6e598deae7ab1b06`。继承 R2-01～03；仅文档裁决，不授权代码迁移。R2-03 后 B-29 的 CI 修复涉及视频识别、MomoPageInspector 与浏览保护，不改本阶段所读的 Adapter、Runtime、读取/OCR 实现。未执行编译、CI、真机；R2-07 完成剩余全仓引用/工程合同闭合，R2-08 冻结施工批次。

## 1. 唯一职责与物理边界

B = business/src/main/kotlin/com/freedom/features/aireply/；A = app/src/main/java/com/freedom/adapters/social/momo/。目标只使用已有 Gradle 模块。原 ChatMessagePort、ChatPageSnapshot、消息 domain、ConversationRepository、ContactIdentityManager 保留唯一合同/实现，不新造读取、OCR、历史、会话绑定系统。已独立基础算法的文件不为目录整齐而重复迁移；共享事务的具体 owner 归入 B/shared/read、B/shared/session、A/shared/read、A/shared/session；业务专属策略归相应业务目录。R2-03 的 profile/identity、R2-02 的 navigation/popup 仍是独立公共事务。

| 职责 | 唯一 owner | 禁止混同 |
|---|---|---|
| 原始页面读取 | AiReplyPageReadCoordinator | 不以 RAW_SNAPSHOT_AVAILABLE 当作页面身份、任务准入 |
| 有界消息读取 | ChatMessageReadCoordinator | 单一结构/OCR flight，不授予写权，不调度业务回退 |
| 平台读取执行 | MomoMessageAdapterComponents 现有 owner | 结构读取、OCR 请求关联和合并；不决策 draft/send |
| OCR 算法/资源 | MomoChatMessageReader、MomoChatMessageOcrProcessor、OcrManager/host | 不复制识别、质量、截图、插件生命周期 |
| 聊天会话证据 | 现有 AiReplyPageEvidence 中的窗口/会话比较及 ChatSessionManagementPolicy 的公共部分 | 不用标题、哈希、窗口结构代替已验证平台身份 |
| 招呼绑定 | ReceivedGreetingsTaskFlowController.greetingChatBinding | 只由原业务 admission 及 replace/clear 操作 |
| 私聊绑定 | PrivateMessagesTaskExecutor 的现有绑定、未完成记录、来源 row/observed detail | 不转移给公共会话“管理器” |

共享会话是证据契约和共用验证，不是单个共享可变会话实例。两业务在同一实际 UI 上复用单 flight，但保有独立业务绑定与证据，不能各建 OCR 调度器或合并不同联系人状态。

## 2. RD-01：单一原始页面读及消息读取执行器

B/AiReplyPageReadCoordinator.kt:9–76 全部迁 B/shared/read/AiReplyPageReadCoordinator.kt，含 AiReplyPageReadPurpose、AiReplyPageReadResult；保留枚举名称（RECEIVED_GREETINGS/GREETING_ENTRY_ROUTE_RETRY 是登记的诊断 purpose，不是专属执行）、observationGeneration 单一递增、异常日志及 ObservationResult 语义。实际 owner Runtime:681、719，所有原调用改 import；ObservationStatus/ObservationResult/AiReplyPageObservationSemantics 的识别权威和状态不动。本轮不重建全局页面 observation，也不把 RawSnapshot 当 READY。

B/ChatMessageReadCoordinator.kt 当前 562 行，混合了读回调仲裁、读恢复、业务 batch、model failure 和私聊 draft/recovery 状态。迁移现有唯一类至 B/shared/read/ChatMessageReadCoordinator.kt；保留构造 :21–43 全部签名及 :45–48 默认 65000ms/20。保留 :61–66 requestGeneration(volatile)/requestInFlight/ocrInFlight/timeoutTask/pendingSnapshot，:104 activeReadTrace，:271–562 isInFlight/request 两个重载/readFreshStructureForSearch/requestOcr/closeRead/startRead/invalidatePending/completeRequest。:69–71/103 messageReadRetryTask/Generation/Count/Trace、:93–95 OCR admission retry Task/Attempt/Generation、:249–269 invalidateMessageReadTransaction/cancelMessageReadRetry 留此 owner，仍由 scheduler 线程/原 Runtime 决定调度与重试条件；:74 lastMessageFingerprint 为共享读诊断去重，:97 draftVisitToken 唯一现有访问代次留此 owner，renewVisit 仅保留 UUID 更新（见 RD-02 对 private state 的同步清理）。不得新增一个结构 flight 和一个 OCR flight 并行处理。

迁移时保留原 startRead :377–505：每次 generation 递增、callbackGate + timeoutTaskRef、callback first-wins、异常与超时竞争、同线程 inline/跨线程 schedule(0)、forceScheduledDelivery、无队列时 schedule 失败清理、timeout 前先 invalidation、adapter reuse invalidation；completeRequest :517–561 先关 flight、检查 owner 与当前页面，调用方同步开启新 read 时不得 drain；结构 flight 合并最新 snapshot，OCR flight 不排队，不复放旧几何。readFreshStructureForSearch :314–328 不截屏、不 OCR、不进入普通 draft 回调，generation + active page + 专属 validator 原样。requestOcr :330–368 发送确认与普通 OCR 共用同一 gate，confirmedBaselineObservationId 传递不变。UNKNOWN、WINDOW_STALE、admissionDeferred 不是成功或空消息。

Runtime:435–480 保留唯一构造，原 isReadRequestAllowed、inspectActivePage、isResultCurrent、shouldDrainPendingSnapshot（招呼不 drain）、onValidatedResult/onTimeout/onAdapterFailure/onRejectedResult/createTrace 的业务协调不在本批改写。Runtime:5709,5746 request；6575,6592 仅 structure search；5891 发送 proof OCR；7294 普通 OCR；11291,11293–11307 无效化/清理。不能把业务分支整体搬进公共类。Runtime:5754–5793 的 resultCurrent 原顺序保持，普通读取必须有严格 session key，独立 history search 走已有专用校验。禁止为让无 composer 可读取而放宽普通回调 admission；同样不能用 send/identity 门禁反向阻断已经授权的 structure-only search。

## 3. RD-02：从混合读取 owner 拆出业务状态及 AI retry

现有混合字段逐组裁决（以下行号均基于本阶段源码）：

- :76 latestGreetingMessageBatch → 现有 ReceivedGreetingsTaskFlowController 内同名字段；:78 latestPrivateMessageBatch → 现有 PrivateMessagesTaskExecutor 内同名字段。Runtime:1874/5947/6891 改 receivedGreetingsTaskFlow.latestGreetingMessageBatch；1884/4819/5948/6629/6897 改 privateMessagesTraversalTaskExecutor.latestPrivateMessageBatch。保留原写入/置空点、批次条件、窗口 key、可空语义；不得新增自动清空时机（尤其历史 send proof）。两者不是 AI 输入或计数成功凭证。
- :86–91 StableVisualReadFailure 及 deferredPrivateReadReturnVisit、:99–102 draftReadRetries/draftRetryTask/draftRetryGeneration/draftRetryTrace、:118 privateOcrRecoveryAttempt；:113–116 recordDraftRetryCancellation、:222–247 clearStableVisualReadFailure/observeStableVisualReadFailure → 现有 PrivateMessagesTaskExecutor 对应职责；observeStableVisualReadFailure(batch,admission,visitToken:String) 将原 draftVisitToken 访问替换为参数，调用 Runtime:7397 传现有 coordinator.draftVisitToken。该观察只用于原 private deferral，原 stableVisualDeferralKey、同 visit/key、同 observationId 或非递增 capturedAt 拒绝、纯媒体2/不可读OCR3及上限不变。renewVisit 后立即由原 reset 调用者执行清空 stableVisualReadFailure/deferredPrivateReadReturnVisit。Runtime:7400–7419,7463,7468,7575,10113,10327,10343,11067,11119–11122,11221,11240–11243,11254,11274 的字段/方法改 private executor；不改变任何 retry delay、任务取消顺序、业务返回条件。若 private executor 当前存在同名成员，R2-07 必须以当前真实唯一 owner 对齐，不建立第二字段。
- :50–58 ModelFailureRetryLane、:80–83、:119–200 的 model retry 实现不是读取机制。将原 lane 整体迁 B/shared/reply/ModelFailureRetryLane.kt，internal class 构造 scheduler:TaskScheduler；保留 failure/task/generation/awaitingDraft、原 scheduleModelFailureRetry/completeModelFailureRetry 的单实例语义，改为 lane 方法 schedule(delayMs,onRetry)、complete(failure,awaitingDraft=false)、record(failure,resetAwaitingDraft:Boolean)、clear()、finishAwaitingDraft()；record 保持招呼只替换 failure、私聊另清 awaitingDraft 的原差异，clear 与 complete 递增 generation、cancel/null、identity === 和调用顺序不改。两个实例由原 Runtime 装配，分别提供给既有 ReceivedGreetingsTaskFlowController/PrivateMessagesTaskExecutor（构造依赖最终由 R2-05/07 固定），父 owner 的私有字段/唯一路径供 Runtime 原业务 retry 决策消费；不在共享读 owner 构造双业务 lane，不创建新的 scheduler。Runtime:796,826,836,860,871,903,916,5240–5245,6979–6985,7577–7579,7655,10244,10302,11048–11049,11295,11299 对应原 lane 改接线。R2-05 批次与本组依赖一并完成，不在 R2-04 施工先复制旧 lane。
- :73 deferredSendProofRetryAttempt 移入既有 shared reply/send-proof 状态 owner，原 Runtime:3059,4027,4767,5872,6405,6538 使用点保留；具体 owner 由 R2-05 检查实际发送事务状态后冻结。绝不归普通 messageReadRetryCount，也不在 cancelMessageReadRetry 清除。:208–220 clearPrivateReadAndModelRetry 按原序分为 private executor 清理 draft retry/privateOcrRecoveryAttempt 与清理 private model lane；原 draftRetryGeneration++、lane.generation++、record cancellation、task.cancel/null、failure/awaitingDraft reset 的相对次序保持。R2-05 与 R2-07 给出精确联合接线后才施工，不留下两个清理入口。
- :106 diagnosticState() 现有字符串由 Runtime 装配合并 shared read、私聊 draft 与两个 model lane 的只读值；共享 coordinator 暴露原 readInFlight/ocrInFlight/readGeneration/queuedSnapshot/listRetry/ocrRetry 片段，不反向引用两业务。Runtime:5186 保留完整旧字段名、顺序、值和脱敏，不形成新的诊断状态 owner。
- Runtime:11293–11305 当前 invalidatePendingMessageRead：retire fault→clear greeting lane→renew visit→clear private stable/deferred state→pendingGreetingDetailReturnBinding=null→按 retainGreetingVisit 清 binding→clear private read/model retry→invalidate read→lastMessageFingerprint reset→日志去重清理→cancelMessageReadRetry。保持原顺序和 retainGreetingVisit 特殊行为。不要因业务独立而删掉当前双业务切换时的共同清理动作；最终由 R2-06 配对调度的明确回调登记，在移除招呼接入后仍清理私聊/公共状态。

## 4. RD-03：平台读取和 OCR 执行归位

A/MomoSocialAdapterComponents.kt:89–119 MomoMessageAdapterComponents 是原唯一 reader + lazy OCR holder。将整个类迁 A/shared/read/MomoMessageAdapterComponents.kt（原同文件的其他组件保留）；原构造、sampleStore、lazy(LazyThreadSafetyMode.NONE)、reader、ocrProcessorDelegate/ocrProcessor 保持。将 A/MomoSocialAdapter.kt:175–183 ObservedOcrPageTree 和 observedOcrPageTree 原 AtomicReference、:9186–9503 readRecentMessagesWithOcr 完整迁入这个 owner，不另建读取执行器。构造追加现有 context/rootAccess/accessibilityGateway/diagnostics/captureOcrTaskLease/onCycleLog（沿用 Adapter 中实际声明类型，原 screenshotCapture 等参数不删）。调用点 :9140–9184 改为 ChatMessagePort overrides 单行委托现有组件；同步/structure-only 仍 reader.readRecentMessages，结构失败仍 reader.structuralReadFailure；普通 OCR false、发送确认 true 与 baseline id 按原传递；不保留旧私有 readRecentMessagesWithOcr。原 Adapter:9505–9510 close 委托组件 close，清空 source evidence，只有 lazy 已初始化才 close；invalidateOcrRecognitionReuse 同理，不为清理初始化 OCR。

来源树 :7865–7888 整段关联逻辑迁现有 owner 的 recordObservedPageTree(result:ChatPageSnapshot, window:WindowRef, sourceTree:AccessibilityTreeSnapshot?, evidenceRun:String?, evidenceLease:TaskLease?)；Adapter 的 inspectChatPage 仍负责取得原 treeEvidence.snapshot、原 run/lease，末尾调用该方法。:7565,7572,7589,7623,7633 的原清理点调用 owner.clearObservedPageTrees()；不将实际 page classification 或 identity pending 逻辑迁入 OCR。保留 weak reference 的精确对象 ===、run/lease/window、NodeTextCapture.NONE、1..480、捕获时间>0、5秒、最多3份、getAndSet(emptyList()) 一次消费；源缺失/错 run/窗口/代次/时间/上下文只记录原 evidenceMissingReason，不把另一页树补作现场。保留所有诊断 eventType/component（包括原 MomoSocialAdapter 标记）、cycleOrigin、runId 及原弱引用边界。

平台 OCR 全链保留 :9186–9503：
1. 原 expectedWindow、原 run/lease/cycleOrigin 捕获，仅用于证据/现有 guard，不新增写授权。
2. retainOcrReadValidity：任一观察失效永久失效本次请求；fresh root 同包/窗/代次与 isRequestCurrent 前后检查。
3. MonitorOverlay.acquireObservationVisibility 先于结构读取；原嵌套 screenshot lease、deliver AtomicBoolean first-wins 及 finally close 完全不变。无 formal target 不启动 OCR，clear reuse、原结构 batch 返回。
4. 原截图 source association 与 OcrObservationContext，绑定原 batch hash；OCR recognize 调用参数全部保持。
5. invalidated→WINDOW_STALE；admissionDeferred→structuralBatch.copy(ocrAdmissionDeferred=true)，不当空 OCR/不计失败；CANCELLED/异常/合并失败的 status、计数、debug flag、日志按原分支；普通成功由 reader.applyOcrResults 唯一合并并按原 limit。
6. 原日志无正文；仅 BuildConfig.DEBUG && OCR_RESULT_DEBUG_LOGGING 的已有受控内存 debug 字段在 Runtime:7752 后置验证处使用，禁止扩展持久化/日志范围。

A/MomoChatMessageReader.kt、MomoChatMessageOcrProcessor.kt、MomoChatOcrResult.kt、OcrBatchAdmissionGate.kt 迁 A/shared/read/；其引用的 MomoChatMessageDirectionPolicy/ReadStatusPolicy/TextEvidencePolicy、MomoChatOcrCandidateMapper、MomoOcrCropGeometry/QualityPolicy/SampleMetrics/TextProjector/VisualSymbolGuard 亦是公共读取基础实现，随包统一归位（仅 package/import，方法体、阈值、参数、常量、方向、裁切、文本 token、身份/版本 key 均不改）。已公共的 com.freedom.ocr、ocr-plugin/api、domain/message、ChatMessageParser、ConversationRepository 保持原目录和权威，不新包装。MomoChatMessageOcrProcessor:107–136 recognitionReuse slot、:138–154 executor/shared manager/diagnostic subscription/process admission/closed、:162–509 recognize、:510+ 逐 crop、:1049–1053 invalidate/close 保持。PROCESS_BATCH_ADMISSION :1150 进程级唯一 gate，不随每业务或请求重建，worker 实际退出释放，caller timeout 不能提前释放；保留 confirmedBaselineObservationId 与像素/结构验证、incoming reuse、独立 outgoing send proof 规则。不得改 OCR 插件协议或复制缓存。

## 5. SES-01：公共会话证据、平台消息列表、招呼专属搜索

B/AiReplyPageEvidence.kt:95–190 从 sameChatWindowGeneration/chatLocatorWindow 到 ChatWindowEvidence、collect/hasSameWindowSession/windowSessionKey、searchChatWindowEvidence/searchChatWindowSessionKey、isChatDetailForPackage/verifyChatWindowEvidence/chatHeaderMatchMode/verifiedPlatformContactId、chatSurfaceKey 迁 B/shared/session/ChatWindowEvidence.kt（selfNavigationMatchesInspection 留原路由证据文件；前段 route/recovery/navigation 亦留原）。检查实际声明边界以方法名为准，不按区间误移 selfNavigation。严格 key 需要 message+input 同窗及 title，search key 允许缺 composer 但要求 canonical list/window/title/代次；保持两者的原差别和格式，surface key 排除 title 且不是授权。B/ChatMessageReadEvidence.kt 原样迁 B/shared/read/ChatMessageReadEvidence.kt；matches*、sendConfirmation*RejectionReason、outgoingSendEvidenceKeys、captureOutgoingSendEvidenceKeys、countMergedOcrTargets、createOcrDebugFingerprint、escapeOcrDebugText 均是现有无状态 evidence，不新造哈希或第二版本。AiReplyDraftCoordinator:9,650,697,874,3073,3220 更新 outgoingSendEvidenceKeys import；保持 revision、LinkedHashSet、missing vs verified empty baseline、redaction 和 4200 char 上限。

B/ports/ChatSessionManagementPolicy.kt 仍为公共会话 policy（保留既有 public API package；不为目录整洁强制迁移此合同）。:132–146 greetingSearchBoundaryEvidence 完整移 B/receivedgreetings/ReceivedGreetingsEntryBoundaryPolicy.kt object 同名方法；保留全部门禁、isCompleteBoundaryEvidence/physicalCollectionBoundaryEvidence 改调用原 ChatSessionManagementPolicy，不复制集合算法。Adapter:2657 改调用专属 object；.py 原定位随方法移动。:150–177 privateBoundaryReadStatus/isEligible 和 :417–436 selectNext 是私聊选择策略，归 B/privatemessages/PrivateMessageSessionSelectionPolicy.kt（保留原 selectNext 具体参数、原 orderBottomToTop、原 stableSessionKey 调用、原排除与排序）。本轮须避免公共 policy 反向依赖私聊；R2-07 同步清点这些三个方法全部实际调用方再冻结移动，不保留旧转发。:49–125 共享集合/位置证据、:179–214 完整行证据、:217–416 公共标题/opaque key/诊断/排序（包含既有 ambiguousSessionIdentityKeys 的通用身份碰撞证据）原样保留；不可合并与 R2-03 中不同语义的 normalizeIdentityDisplayName/hash 算法。

A/MomoChatListSessionPolicy.kt:68–86 receivedGreetingsEntrySearchViewportFingerprint 整段迁 A/receivedgreetings/MomoReceivedGreetingsEntryViewportEvidence.kt；同名方法，hasValidBounds 调原公共 policy，stableSessionKey/validatedCollectionRows 原 API；保留 sourceKey/row geometry/collection/scroll capability 字符串拼接及无证据空串。Adapter:18 import 与2641 调用改新 object。MomoChatListSessionPolicy 剩余类/方法、MomoChatListSessionExtractor/Extraction 迁 A/shared/session/，公共页面真实读取/节点回收、collection、系统行分类、fire/unread 事实、几何和限额不改。

**重要裁决：** Extractor:609–610,729–744,887–908 对“收到的招呼” preview 的 unread 投影，及 Policy:499–581 的 SYSTEM_ENTRY_NAMES（含收到的招呼）是平台消息列表的真实系统行事实，私聊仍必须识别/排除。即使未来下线招呼自动业务，该入口还可能存在于第三方 App，不能从系统行排除集合删除。保留共用 extractor 这段只读证据（变量 greetingPreviewUnreadObservations 可改为 systemEntryPreviewUnreadObservations，但仅在原精确名称条件下使用，不扩到其他行）；它不启动招呼、不持有招呼任务状态、不授予写权。登记为平台兼容保留而非活动业务残留。禁止为了零关键词命中把系统行变成私聊候选。业务专属 discovery 边界和 viewport fingerprint 已单独归位，原消息列表不依赖招呼业务类。

ChatPageSnapshot/ChatMessagePort/ChatSessionManagementPort 现有跨层合同保留；不创建第二 snapshot/port 实现。R2-07 才完成 ChatPagePort 招呼接口拆分与所有实现者接线。ChatSessionManagementPort 的 list capture/row tap/private navigation 及 shared detail identity（R2-03）现有方法默认值、回执和安全行为保留，后续私聊独立化不得把共享结构/identity method 整体移除。

## 6. SES-02：两业务绑定与读取入口

Runtime:1106–1243 greetingBindingRejectReason/greetingBoundReadPreparationRejectReason/compareGreetingBindingEvidence/isVerifiedRecoveredGreetingDetail/ensureGreetingChatBinding：保持 ReceivedGreetingsTaskFlowController 单一 binding owner，属于招呼专属；这些函数随 R2-07 招呼 wrapper 归位，不并入 shared read/session。尤其 preparation 允许已有同窗绑定的 title 暂缺但严格拒绝不同 title、行、visit、lease、代次、offscreen/unsafe scan；严格 OCR/send 验证仍须真实 identity/window key。Runtime:1246–1285 establishCurrentSessionBinding/rebindVerifiedPrivateChat 及 private detail/search/observed binding 仍 private executor+原 runtime，保留源行、身份、检查点、持久化成功后 READING_SESSION；不要求身份已绑定才允许合法 history search。禁止把两个 binding 合成一个 mutable CurrentConversation。原历史查询 preload ContactHistoryResolver、repository、已确认身份/当前窗 fallback、去重及 no raw content 保持。

Runtime:5653–5747 readVisibleMessages 双业务准备与恢复；5754–5793 result validation；6829–7345 handleMessageReadBatch/OCR continuation 是父业务和共享事务之间的现有接线，不直接把大函数移公共。精确分段原则：6829–6876 公共 batch diagnostic/stale/busy 与当前 lease gate 保留 Runtime 协调；6877–6898 各业务写自己的 verified baseline；6900+ observed detail、history send pending、私聊 search/身份/样本/业务终态及招呼条件仍相应父业务；7264–7344 共同 OCR start 调原 shared coordinator，私聊历史 preload 和两路回调验证保留各自业务策略。实际大宿主拆分与精确 callback 依赖由 R2-07 完成，不能由 Codex 临场设计。发送确认 read :5882–6017 与 R2-05 的发送事务设计衔接；未决历史 send 不准落入新 draft、search、return 或别的 visit completion。所有父租约、run、visit token、identity 和新鲜窗验证保持，禁止将 raw batch 直接送模型。

## 7. 验收及工程接线

RD-01 单一读取 owner → RD-03 平台 OCR/证据 → SES-01/02 公共证据与专属入口；RD-02 与 R2-05 联合冻结，R2-06 保持生命周期，R2-07 补齐全量实际消费者及路径合同。每次迁移同时移除旧声明、同步接线与验证，不保留同名 alias、平行 coordinator、旧业务字段。业务专属代码仍正常运行；历史数据、导出及安全测试不删除。

已读取测试入口：
- PrivateMessagesGoldenClosureTest:392 主闭环；266/288 搜索/读取失败；925/1016 未读边界；1433–1472 普通 retry 与 send proof 分离、重复 callback、最新 pending；1553/1586 历史 preload；2510 招呼准入与 stale source。
- ReceivedGreetingsGoldenClosureTest:68 主闭环；321/342 交接及旧回调；551 严格窗证据；1384 定时器代次；1486 binding 更换。
- BusinessMessageSessionProtectionTest:234/251/306/344 消息 identity/session scope；678/769/773/784 窗及结构 key；927/950/1022 系统行不进入私聊；1054/1066 title 与平台 ID；1494/1534 preload；1939 logical/revision；2447/2604/2626/2762 恢复/旧代次。
- OcrProtectionTest:842/855 不复活旧截图；1254–1363 exact baseline/pixels/structure；1736/1800/1837/1864/1878/1935/1948 logical ID、方向、质量、纯符号、空 OCR、debug redaction；保留所有 fixture。
- MomoReceivedGreetingsProtectionTest:1041/1284/1320/1416/1488 入口搜索不采用私聊已读边界、viewport、未派发与重置；系统行规则不可删除。浏览主黄金闭环亦须保持。
- tools/architecture/test_responsibility_ownership.py:32,131,397,401,413,446,531–532,587,831 旧路径/唯一 owner 检测；tools/architecture/verify_boundaries.py:2343,2372,2398,2441,2445,2644 原具体源码门禁；路径/符号重定位，不放宽原条件或排除新路径。R2-07 核实完整映射、导出、fixture、CI 后才交给 Codex。
- 新负向验收合入现有保护文件：保留 structure-only search 的 composer-absent 区别；普通 OCR/发送不得消费这份较弱证据；busy/timeout 旧回调不得释放实际 worker 或跨 run；招呼移除临时实验中“收到的招呼”系统行仍不可当私聊、无活动招呼 entry search。保留所有现有断言，避免增加测试文件。

## 8. 进度和限制

已裁决 266 混合读取状态、328 专属搜索边界、062/063 中真实平台系统行事实与专属 discovery 的分界、259 原始读取、267/257 公共证据，明确主要源码消费者及目标位置。附符号台账。R2-05 仍须完成发送 owner/模型重试精确接线，R2-06 交接清理，R2-07 全引用/剩余 wrapper 与工程合同闭合；这些任务由 Chat 完成。当前没有本地编译调用图、未验证仓外消费者、未执行迁移、测试、CI、真机，不能宣称 READY。
