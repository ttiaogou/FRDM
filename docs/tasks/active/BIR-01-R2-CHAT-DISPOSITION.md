# BIR-01-R2｜Chat 源码复审与架构裁决（阶段性证据）
 
状态：R2-01～R2-07 补充设计完成；R2-08 架构冻结与正式施工任务书待执行 / NOT_FOR_IMPLEMENTATION。不是 Codex 的新审计任务或代码施工授权。
基线：PP-DEV 0421acf2553c7606f36b082a2fcb283b32c2b6ee。R1 审计基线 e1bc4ed7 已前进，B-41 涉及 AiReplyDraftCoordinator、AndroidAccessibilityGateway、AppCompositionRoot、诊断接口及相关工程检测；本文件以当前读取的源码为证据，不能沿用旧行号假装完成核验。原 R1 文档保留，以下已明确的纠正优先于其矛盾描述。
 
## 1. 复审分工与范围
 
Chat 负责源码引用闭合、架构裁决、目标目录、接口、状态、精确符号迁移、旧实现退役与施工批次；Codex 仅实施已经确定的设计、更新接线和执行验证，不承担再次全仓审计或自主架构决策。以下裁决是后续设计输入，尚不是完整施工清单。
 
当前招呼必须保持运行，正式分支不停止入口、不解除活动路由/租约/恢复、不关闭持久写入、不移除黄金闭环。R1 的 S05 中属于产品下线的操作、S06 中移除黄金闭环的操作，移到未来退役手册与临时隔离实验，不能进入正式独立化实施。默认保留原数据、键、格式、历史解码和读取合同，不执行 purge；只在后续实际下线决策时讨论数据期限。仓内接口职责拆分是设计目标，保持行为与所有有效消费者；外部合同未验证，不宣称无外部消费者。临时物理移除实验单独授权、不合并正式分支。
 
## 2. 已确认的台账错误与归属裁决
 
下列行号基于本文件基线。路径前缀：
- A = app/src/main/java/com/freedom/adapters/social/momo/
- B = business/src/main/kotlin/com/freedom/features/aireply/
 
| ID | 实际证据 | Chat 裁决 |
|---|---|---|
| BIR-PROD-138 | A/MomoSayHiTraversalCheckpointStore.kt:8–59,86–89，检查点 load/save/clear/失败重试，不存在 parseDistanceToken | 保留 GREETINGS_ONLY；退役台账末行把 138 改为 132，138 的文件迁移记录保持；不得从 store 提取不存在的解析方法。 |
| BIR-PROD-132 | A/MomoSayHiProfile.kt:112 parseDistanceToken；R1 已发现 MomoConversationFilterEvidenceParser 复用 | MIXED；仅共享标量解析归入平台公共 profile evidence/解析区，保留招呼 profile 模型。冻结数值、格式、空值与错误输入行为。 |
| BIR-PROD-125 | A/MomoSayHiListReturnConfirmationPolicy.kt:7–50，lastWindowIdentity、lastSampleAtMs、stableSampleCount | SHARED_TRANSACTION，有状态的稳定样本确认，非无状态。共享算法、独立实例；默认2个样本/500ms与所有重置条件保持。目标公共 navigation；名称建议 MomoReturnStabilityConfirmationPolicy。 |
| BIR-PROD-084 | A/MomoCompletionBackRetryGate.kt:4–60；Adapter:384,398；Components:359 | SHARED_TRANSACTION；归公共 navigation；保留 onSubmitted/mayRetry/maySubmitProfileBack/invalidateSamples/reset 及独立 submittedAtMs/confirmation。不可把私聊、招呼、资料页返回实例合并。 |
| BIR-PROD-093 | A/MomoIdentityVerificationResult.kt:7–42；Adapter:3011,4066,4087,7684,8258；Components:561 | 共享身份采集结果契约（无可变状态），归公共 profile/identity；原四态、终止条件及显式冲突判定不改。 |
| BIR-PROD-259 | B/AiReplyPageReadCoordinator.kt:9–76；Runtime:681,1341,1356,2008,2375,3197,5260,5632 | 共享原始页面读取入口，不是业务导航事务。归现有公共页面观察/读取职责。仅有一份 observationGeneration；read 不负责页面业务裁决。目的枚举是诊断/请求合同，保留实际行为；招呼专属目的未来由接入清单处置。 |
| BIR-PROD-262 | B/AiReplyStartupReadinessCoordinator.kt:39–107；Runtime:482,9161 | 共享 AI 启动就绪事务，不是新的全局 READY 权威。markReceivedGreetingsWorkAreaConfirmed 的实际动作是初始化完成、workAreaConfirmed=true、cancelRecovery；不要直接替换为 markWorkAreaConfirmed（后者不清 initializationPending），也不要直接使用 markInitializationComplete（带日志及条件分支）。在目标设计中改为中性已验证工作区确认入口并保持原动作；状态仍由此 owner 持有。 |
| BIR-PROD-269 | B/CrossTaskGreetingsHandoffRetryGate.kt:12–51；Ownership:91；Runtime:3525–3532,3660–3665 | 私聊↔招呼交接专属协调事务，非所有业务通用的恢复能力。归 AI 业务组装/配对调度；复用 RecoveryScheduler.readOnlyRetryDelayMs，绝不新增恢复状态机、独立租约或授权。evidenceKey、consecutiveFailures、waitingForReadOnlyRetry 由原 gate 独占；定时任务由配对调度 owner 持有。 |
| BIR-PROD-306 | B/ai/ReplyTaskRepository.kt:22–41,47–65；DraftCoordinator:615–668,2389–2409,2441–2480,2939–2955 | MIXED 合同：Repository、ReplyTaskRecord 和状态转换为共享账本；GreetingReplySource、招呼专属证据语义为业务策略。保留 originTaskId/greetingSourceHash 持久化字段和旧记录解释。不可删除共享 ledger 或把其移入招呼域。输入合同的中性化、hash 算法及历史兼容须有完整发送链裁决后才允许实施。 |
| BIR-PROD-147 | app/.../application/TaskLaunchParameters.kt:10–43 | 共享启动表单/配置合同，非招呼独有装配类。maxDistanceKm/minAge/maxAge/maxLastActiveMinutes 构建现有 ConversationFilterSettings；imageSendThreshold/messageInterceptionThreshold/imageResourceUris 保持现有独立职责。不要为分离招呼拆掉配置表单、持久格式或图片校验。保留当前路径，登记过滤配置消费为接入。 |
| BIR-PROD-328 | B/ports/ChatSessionManagementPolicy.kt:99–146,150–179；Adapter:2655 | MIXED。将 greetingSearchBoundaryEvidence（132–146）完整移至招呼专属 list-discovery policy，依旧调用共享 physicalCollectionBoundaryEvidence 与 isCompleteBoundaryEvidence；不得复制集合边界算法。privateBoundaryReadStatus/isEligible 是私聊策略，不是招呼规则；保持原 system-row 不可选保护，后续私聊独立化时归位。本次不顺手搬全部私聊策略。 |
| BIR-PROD-133 | A/MomoSayHiProfileDeferredRetryGate.kt:11–102；Components:358,393–419,454–469 | 新发现 R1 专属分类错误。ProfileScrollOutcome 和 gate 已在共同 ProfileCapture 中使用，私聊 PendingInboxIdentityCapture 继承它；招呼独有文件清单不得直接移除。候选归公共 profile，按所有实际调用追踪后确定是否整文件迁移。gate 有每访问实例的可变状态，保持原延期策略。 |
| BIR-PROD-134 | A/MomoSayHiProfileScrollPolicy.kt:38–102；Adapter:4195 附近的共享 advanceIdentityProfileCapture（4113 起），其调用者为 4009 与 8224 | 新发现 R1 专属分类错误。resolveIdentityViewport 已是两个业务的共同身份资料页滑动逻辑；不得随招呼目录删除。剩余 resolveViewport/permitsIdentityProfileScroll 调用范围仍需核实，先定为 MIXED/共享成员候选，不整文件搬移。 |
 
上述新发现说明 R1 的35个独有对象仍不能直接当作可整体删除的白名单；独有数及共享/混合数须在完整引用闭合后重算。
 
## 3. 公共事务物理归属设计（明确设计建议，不是新增模块）
 
现有 app Momo adapter 的公共事务目标目录：`app/src/main/java/com/freedom/adapters/social/momo/shared/navigation/`、`shared/profile/`、`shared/popup/`。公共业务事务目标目录候选：既有 business aireply 下 `shared/read/`、`shared/reply/`、`shared/session/`，业务组级调度/接入保留其独立职责，不伪称通用恢复。目录归属不新增 Gradle 模块、平行协调器或第二权威入口；最终实际路径以完整引用核验和批准的职责变化为准。避免将通用基础能力放进某一业务专属包。
 
### 3.1 公共导航：现有权威实现如何归位
 
真实链：A/MomoNavigationController.kt:32 findClickableNodeForLabel、84 findClickableHomeTabContainer、141 ReturnSource、143 ReturnTarget、147 returnTarget；A/MomoSocialAdapter.kt:6850–6869 findPageReturnTarget、6872–6905 submitPageReturn。后两者是现存公共返回入口，不只是招呼代码。
 
已核实消费者：Adapter:583 IMAGE、673 PROFILE、712 附近返回、797–798 附近派发、4460–4466 CHAT、4915–4941 PROFILE、5686–5698 GREETINGS、7534 INTERCEPTION。MomoSocialAdapterComponents.kt:52 构造导航控制器；Adapter:1121,1130,1135 使用现有查找方法。
 
归属设计：把已有 MomoNavigationController 与返回确认 gate/稳定采样放在公共 navigation 区；将上述两个公共返回入口的实现归到同一个导航 owner（不能再建第二控制器）。以原 ReturnSource/ReturnTarget、commandId、ownerCurrent、sourceCurrent、onResult 保持输入输出语义，复用现有真实窗口/手势授权及目标定位依赖。源页面类型/目标证据由调用业务提供，手势完成仅报告 ActionDispatchFact，不得当成目的页面确认。DETAIL/LOCATION 所需 slot 继续由既有 browse pageInspector 提供，不搬其算法。当前 freshMediaSnapshot（6907 起）还被 image/album/selector 6925–7425 多处消费，不属于单纯导航函数；保留唯一实现，后续在共用窗口观察职责中明确位置，导航不得复制快照算法。
 
切换必须同时保留：当前窗口及源重检、sourceCurrent/ownerCurrent、GestureTerminalReceipt 去重、GestureApi 唯一执行、原 tap 时长及 feedback intent、B-11 无系统 BACK、业务自己的目的页面验证。确认使用两个真实新鲜样本且每事务实例独立。不得把完整导航事务简化为仅调用点击接口；是否已到目标由原事务结果验证，不允许物理提交即标成功。
 
当前尚未逐一确定所有外部调用、测试替身与移动所需 import，不能作为直接施工任务。
 
### 3.2 公共资料页与身份采集
 
事实：A/MomoSocialAdapterComponents.kt:221–236 PendingInboxIdentityCapture 继承 :244–471 ProfileCapture；:475–476 greetingProfileCapture 单独创建实例；:479–496 resolveCapturedProfileIdentity 调用现有 ContactIdentityManager。Adapter:3974–4103 为招呼业务包装；:4113–4233 advanceIdentityProfileCapture 是共同 ID 读取执行器，:4009 招呼及 :8224 私聊两处调用；:4235–4248 是共享结构验证。资料页投影 MomoPageInspector.projectIdentityProfile 仍是现有识别权威，不修改指纹。
 
归属设计：将 ProfileCapture 及其 ScrollToken/ReadDecision/PersonalVisit 内部结构、readVerifiedProfile/decideRead、滚动保留/结算/UNKNOWN 退役、profile BACK 状态保留在公共 profile 事务唯一 owner。将已存在的 advanceIdentityProfileCapture/IdentityProfileReadStep/isIdentityProfileActionWindow/hasCurrentPersonalProfileStructure 公共职责与该 owner 对齐，独立实例与绑定保持。共享 parser、MomoIdentityVerificationResult、已核实的公共 profile retry/scroll 成员归位；ContactIdentityManager 保持领域解析权威，不下沉到 Android 适配器内重建。ProfileCapture 原宿主的 pendingInboxIdentityCapture、failedInboxIdentityCaptureKeys、verifiedInboxIdentityByAnchor、completedInboxIdentityOutcomes 等私聊 run-local cache 不当成所有业务共享的资料页访问状态。
 
父业务保留：选择哪条消息/哪行/哪个联系人；进资料页的合法来源与原页面验证；招呼的 selected row、filter evidence、遍历/延迟处理；私聊的 anchor/cache/结果消费。公共事务内部完成真实资料页确认、读取/局部滚动、结果、返回及局部重试；不重新裁决主任务准入，不共享跨访问可变状态。当前 SourcePage(greetingsList:Boolean) 是共享 ID 读取器中的业务类型泄漏，需要以由调用方传入的原页面证据契约消除；保留原 return source 判定等价，不允许将所有源页视为同一证据。
 
注意：Adapter:4009 调用提供 visitCurrent、scan budget、onProfileObserved、onScrollReserved、onScrollSettled，后者还承载招呼阶段推进。必须在精确施工设计中保留这些边界，不能整段移动招呼包装器当作共用执行器，也不能让共享执行器反向依赖招呼业务。
 
### 3.3 公共弹窗
 
A/MomoPopupCandidatePolicy.kt:77–88 EXPECTED_CARD_DECK_VIEW_IDS、126–132 isInsideExpectedSayHiCardDeck、134–160 candidateScore、162–176 isExpectedDeckCandidateSuppressed 是招呼卡片平台事实渗透点。:93–124 inline chat/card 与通用安全评分仍存在。MomoPopupInspector:62 inspect、305 inspectBlockingOverlay，Adapter:1225–1232、4386、4834 仍调用共享安全判定。公共 popup owner 仍唯一；仅将精确卡片事实移至招呼平台适配策略，并通过证据输入传给共享评分，不能把 Critical overlay、真实关闭控件、B-18 pending command/window 绑定移给业务或恢复语义 dismiss。
 
## 4. ChatPagePort 接缝裁决
 
B/ports/ChatPagePort.kt:10–49 的 ReceivedGreetingsTraversalStatus、ReceivedGreetingsBackResult、ReceivedGreetingsPageArrivalStatus 与 94–290 的招呼能力、导航、观察、检查点、身份、回执、无发送、延期、返回等全部方法（含重载）归招呼业务专属接口候选 `receivedgreetings/ports/ReceivedGreetingsPagePort.kt`。MessageWorkAreaNavigationOutcome（51–57）、supportsTargetPackage、inspectChatPage、ensureMessageWorkArea 两个重载、supportsVerifiedMessageWorkAreaNavigation、refreshKnownChatRegions 保持公共聊天页面接口。禁止在公共接口继续新增招呼专属方法。
 
最终方案须由 Chat 先确定全部实现者、fixture、注入与调用点，保持现有 unsupported defaults、重载回调语义、owner/sourceCurrent guard、已存在的支持判断及非成功结果。不能以新增默认成功或长期双轨桥接完成拆分；编译级验证前不能声称已完全闭合。当前未证明仓外 API 消费情况。
 
## 5. 仍由 Chat 负责的未完成项（不是 Codex 待审任务）
 
- R1 mixed 表22条通用目标仍需逐符号精确归属；本轮从实际 Runtime/Adapter 源码定位大量招呼相关声明，但名称命中不是语义边界证明。Runtime 11347 行，Adapter 9619 行；具体符号的完整输入输出、字段访问、捕获闭包与调用链尚未全部闭合。
- 导航/资料/弹窗已确定真实权威链与部分精确边界；尚需完整生产消费者、测试 fixture、旧成员退役及依赖注入清单，才能形成逐批可执行任务。
- 读/OCR、会话、AI/发送、任务交接/恢复的公共与业务策略分离，需逐条复核；尤其 B-41 后的 DraftCoordinator 3769 行、接入及诊断变化；ReplyTaskRepository 共享字段与招呼证据语义不能机械拆分。
- 全部修正后重新计算 R1 的分类覆盖、修复对应台账、将 TSV 链接替换/补充为真实生产符号引用、核实 20 个外部接入与全部非生产消费点；形成明确旧位置、目标文件、接口、调用、状态、回归入口一一对应的清单。
 
本次仅文档复审、源码静态定位。未运行 JVM 编译、Gradle、CI、真机或临时删除实验；可用 GitHub 代码搜索覆盖默认分支，不得冒充 PP-DEV 编译器全引用图。源码确认到的结论已记录，尚未完成全部八项缺陷核销，不可宣布 READY，不将剩余推理交给 Codex。

## 6. R2-01 分类基线收敛记录

R2-01 完成限定分类任务，当前索引和纠正以 `BIR-01-R2-01-REPORT.md`、`BIR-01-R2-CLASSIFICATION-BASELINE.tsv`、`BIR-01-R2-01-EXCLUSIVE-REVERSE-CONSUMERS.tsv`、`BIR-01-R2-01-BASELINE-DELTA.tsv` 为准。源码基线 `250e6a3f437689e5eaa546ad8734b839f52736a0`。四个原专属文件（122、128、133、134）不得整文件归招呼，306 改混合，125 有状态，138/132 退役编号纠正。133/134 基于实际双业务 profile 入口已裁决为共享事务，122/128 为混合。31 个剩余专属候选中 130 暂无外部生产命中，保持 HOLD。R2-02 至 R2-08 尚未完成；仍为 NOT_FOR_IMPLEMENTATION，不授权实际删除或迁移。

## 7. R2-02 公共导航/弹窗设计记录

本阶段具体设计见 `BIR-01-R2-02-NAVIGATION-POPUP-DESIGN.md` 与 `BIR-01-R2-02-SYMBOL-DISPOSITION.tsv`，源码锚点 `a416f66c6a8283e7d00216c6e9ca01b1ec984d73`。公共返回执行迁入原 MomoNavigationController，专属返回 matcher 与 deck 事实从公共层分离；共用返回采样/gate 各事务实例独立；共用取证 scanner 中性化；公共 popup inspector 统一扫描、物理关闭证据及现有无状态关闭选择，实际关闭仍由原授权父事务持有。本阶段已完成定向符号/接口/状态/旧位置设计；R2-07 全量编译级引用与工程接线闭合未完成，不作为 Codex 单独施工授权。B-10/B-11/B-18/B-29 不核销。

## R2-03 资料页与身份事务设计

已完成限定设计，详见 `BIR-01-R2-03-PROFILE-IDENTITY-DESIGN.md` 与 `BIR-01-R2-03-SYMBOL-DISPOSITION.tsv`。当前源码基线 `fa8b269442c6660baef1897550a787fa4bc60e08`（含 B-29）。纠正详情身份 owner 同时服务招呼 recheck 与私聊、PersonalDynamicVisit 并非附近独有的职责认定。保持 B-10 因果导航、B-29 结构确认及双业务访问实例隔离；未执行生产迁移/全引用闭合/编译/CI/真机。R2-07 精确引用与剩余 wrapper 收敛、R2-08 冻结施工仍未完成。NOT_FOR_IMPLEMENTATION。

## R2-04 公共读取、OCR 与会话事务设计

已完成限定设计，见 `BIR-01-R2-04-READ-OCR-SESSION-DESIGN.md`、`BIR-01-R2-04-SYMBOL-DISPOSITION.tsv`。源码锚点 `419f6dcf59771e199bf446cb6e598deae7ab1b06`。冻结单一结构/OCR flight、现有平台读取 owner 与 OCR 资源/证据归属、两业务独立绑定和 baseline、严格 session vs structure-only search 契约；招呼专属搜索边界与 viewport evidence 分离，保留第三方平台系统行排除事实。模型失败 lane 与 send-proof retry 需 R2-05 联合精确接线，R2-06 生命周期，R2-07 余下 wrapper/全引用及工程合同闭合。未修改生产代码、未编译/CI/真机。NOT_FOR_IMPLEMENTATION。

## R2-05 公共 AI 回复、草稿及发送事务设计

已完成限定设计，见 `BIR-01-R2-05-REPLY-SEND-DESIGN.md`、`BIR-01-R2-05-SYMBOL-DISPOSITION.tsv`。源码锚点 `26fd46888171f6c2fae96bff3d91d75365469cb3`。保留单一 draft/send owner、原账本字段和严格历史来源；纠正 R2-04 私聊真实 TraversalTaskExecutor owner，确定两业务独立 model lane 与现有 page observation 独立 send-proof backoff。R2-06 交接生命周期、R2-07 全引用与工程合同、R2-08 冻结待完成。未修改生产代码、未执行构建/CI/真机；NOT_FOR_IMPLEMENTATION。

## R2-06 任务交接、恢复及业务状态归属设计

已完成限定设计，见 `BIR-01-R2-06-HANDOFF-RECOVERY-DESIGN.md` 与 `BIR-01-R2-06-SYMBOL-DISPOSITION.tsv`，源码锚点 `9ac52534d6d9d42b1913828ea4aae0918ff04783`。配对调度归 integration/paired，原租约权威不变；两业务恢复 adapter/verification 独立归位，保留共享恢复核心及 primary/verification lane、原 checkpoint/未知发送、真实返回和用户 stop/reconnect；观察 watcher 独立、startup gate 中性化、局部 gate 业务状态归原对应 owner。265/271/278 纠正为 PRIVATE_ONLY，R2-07 回填最终分类表和全部精确引用/工程合同。未修改生产、未执行构建/CI/真机；R2-07/08 尚未完成，NOT_FOR_IMPLEMENTATION。

## R2-07A 混合宿主、接口及接入补充（阶段性）

已完成部分设计，见 `BIR-01-R2-07A-HOST-PORT-INTEGRATION.md`、HOST-SYMBOL-INDEX、EXCLUSIVE-TARGETS、PRODUCTION/ENGINEERING/FIXTURE-REFERENCES；分类基线回填10个对象。R2-07 尚未完全闭合，尤其大混合主干分支/闭包与全仓反向引用；工具调用上限、本地无完整 checkout，未编译/CI/真机。当前仍 NOT_FOR_IMPLEMENTATION，下一步继续 R2-07B，不提前进入 R2-08。

## R2-07B 关键分支切割及接线补充（阶段性）

已记录17条实际源码切线，明确招呼 active/UNKNOWN、读取/OCR、发送确认/无发送终态、配对返回及 Adapter lifecycle 的控制流、原 owner 与旧位置退役要求；补充 Runtime qualified 端口调用和外部接入引用。见 `BIR-01-R2-07B-BRANCH-CUTOVER.md`、`BIR-01-R2-07B-BRANCH-CAPTURE.tsv`、`BIR-01-R2-07B-PORT-CONSUMERS.tsv`、`BIR-01-R2-07B-INTEGRATION-REFERENCES.tsv`。并行私聊包名与 paired state 方案尚待统一。R2-07 仍未全闭合；未运行编译/CI/真机，NOT_FOR_IMPLEMENTATION，不进入 R2-08。

## R2-07 最终源码收尾裁决（取代此前 07A/07B 的阶段状态）

状态：**SOURCE_STATIC_COVERAGE_COMPLETE / R2-08_FREEZE_PENDING / NOT_FOR_IMPLEMENTATION**。本次静态生产源码范围已完成；不再增加 R2-07 子阶段。既有各阶段设计及本节接线继续有效，本节与新增 R2_07 台账列优先于旧行号或冲突的中间描述。并非编译、生产迁移或物理删除验收。

### 1. 真实覆盖、基线及直接引用

- 固定 PP-DEV 7405e6b2daa15723b8c0ccb447ca6d96ef4ab696 逐文件实际读取 454 份生产文本；216、217 两 PNG 只核树和 blob。Git recursive tree 未截断，456/456 tracked src/main 路径与原对象 ID 一一对应，434 Kotlin，22 非 Kotlin。全部文本读取成功；不沿用历史 351 个无命中结论。
- 扫描期间 HEAD 前进至 6757a837ead2206bc01fb5a8352713fe2851183b（B-29 后续治理及并行私聊文档），对 compare 的 11 个变更生产路径重新读取、复算命中、精确名称与当前 blob；其余已核文件内容不变。未修改或回退这些并行提交。
- 正则 greeting|sayhi|EntryTargetStabilityResult（大小写不敏感）：101 文件、4118 命中行、353 文本文件无该范围命中。查原两根包 wildcard import（momo.*、aireply.*）无命中。数值为词面行而非调用边。
- 30 专属候选文件逐一实际读取顶层声明，合入伴随类型/函数、ChatPagePort 三状态与 39 个去重专属方法名称（原重载声明保持），形成 92 个命名扫描范围。对全部 101 命中路径作精确 token 扫描，38 个路径有精确命中；并行变更后重新生成全部 38 路径的实际行号。声明、注释、同名 wrapper 可能在其中；不宣称 JVM 语义引用图。CLASSIFICATION-BASELINE.tsv 追加当前源码 SHA、词面命中行数、精确符号:行号和覆盖状态，456 条均有记录。旧列保留其历史来源；当前实际 blob 以 R2_07_verified_blob_sha 为准。
- 更新 PORT-CONSUMERS.tsv 为 Runtime、Executor 实际 receiver.method 调用，原 capability 行遗漏的 supportsReceivedGreetingsPageRecognition :91 已并入。Adapter 的实现/内部调用、Flow 的同名 wrapper、watcher/status 消费者分别见精确索引。ChatPagePort:94–290 所有专属方法及 10–49 三类型整体移动，51–91 共享合同不动；默认拒绝、重载回调、owner/sourceCurrent 原样，禁止旧接口长期 forwarding。
- 无招呼前缀的 EntryTargetStabilityResult 仅 NavigationFlowController 与 Adapter，随专属控制器迁移。130 NicknameClickHitPolicy/Result 生产直接命中仅自身；本轮最终退役裁决已核实 8 项有效测试并登记，原实现及测试随专属包迁移，不新增生产调用、不删除。
- 下列旧台账 blob 与当前基线不同，全部实际刷新到新列，旧审计锚点不得当当前行号使用：
- BIR-PROD-019: 3ba44d96e58942f78666040ba7307f5526c8de82 → 507d59520c42887c654c8898fbcc9f48e36b663f
- BIR-PROD-089: 65f8216fa2cca680865b7758c0b206370fcd7430 → c4e400607984534ca23b4b26efb8c179595d6068
- BIR-PROD-092: d1f856d6170adbcdfccdecc09520018ec1be711e → b30d73ca7b7096052e5408003691a10028c5e901
- BIR-PROD-109: 456f9b551533623280c929d62f2bb9f857135fa1 → 2e3460dd6e29f038eb1fcac9851db7fb8e7d9ad3
- BIR-PROD-110: e6d3a21497e35857aec976fbc74e6234121dce6b → 492c6da997270a01d7c8961aac29664744a05668
- BIR-PROD-111: a58bf4c8b5b1bc5bd38a14bad4e2e45070474c61 → fb41211b635cc10b68461607f6e9cbabcd90fb09
- BIR-PROD-119: c3560c93fc19bb5acec659a040a216ef491d3503 → 4961a8faf14cade075da51f1f7c31abb671052e5
- BIR-PROD-120: 530256f13b8f444928a49d997cf3e80a959016b8 → 89eb26e0032f5035a598f516b5cfa18167534571
- BIR-PROD-123: 428eca8f5fa6c1b849858f3dd67d0a51a2184140 → a6d722e581ef33666baf683e2de7e369c18d665a
- BIR-PROD-129: d96024e0e4f0968f08b219ba6b69add202f35070 → 48e939e76ee0cc523f151fcdf8b16dd876a7636c
- BIR-PROD-132: cae7e92c8ecc5a2ca0a065e3adbcc423859581db → bb2f3e4abc2e0338ca046963b5dec436ef2e3697
- BIR-PROD-141: 3cb840f7d8b137b94a57957c34f875a5b263f585 → 05cb7e54589e1ea298ce88a1f5bfbc3cd32f62d5
- BIR-PROD-235: 1d2574a436ae81e6112dcd3b442cc911d9f57e2e → 3b3dea599db0c0b59783b331666c3b6bf659dcd6
- BIR-PROD-237: 8f7b634e18d1dfc01ab1dd0bb273d13ee87f8e97 → 1a8188840680a156a69d037bc36dcf130d68ee82
- BIR-PROD-255: e53c6f4bb40fa7a78a7b6a7b8f09ec2809d40666 → bc3913746f97fd152b5fbb7d778e74202c7e7093

### 2. B-29 并行变更的强制覆盖裁决

本次实际核验 6757a837ead2206bc01fb5a8352713fe2851183b 的生产变更和 patch。以下覆盖 R2-07A/07B 对旧 Activity 入口、旧 card method 和旧位置的描述。正式迁移只搬现行实现，不恢复前一版门禁。

- MomoSayHiActiveCardResolver:26 resolveConfirmedForeground(tree,index,candidatePaths,candidatesExact) 统一前景卡片结构确认；完整树、候选非空/精确、包及 parent 包匹配后才原 resolve。Inspector:200 与 CardListTapPolicy:75 同一实现；禁止重建。CardListTapPolicy 原 Activity 强制拒绝已换为 windowId 匹配、真实前景卡片和精确列表控件，且真实招呼列表冲突拒绝。分离后 CardListTapPolicy 的 list fingerprint 调共享只读投影，不为了该判断 new 一整份专属 inspector。
- NavigationFlowController:37 cardListRequest: Triple<String,String,String>? 归同一专属 flow；:170 markCardListTapSubmitted(requestId,windowKey,targetSignature): Boolean、:183 ownsCardListRequest(...): Boolean、:188 finishCardListRequest(requestId) 与失败/重置/双样本 list confirmation 的清理保持。由原 phase、稳定采样、非空命令、原窗口 key/target signature、无 pending 请求决定；不得退回无参 markCardListTapSubmitted 或 Activity 判定。shouldAwaitProfileCardEvidence(cardStructureConfirmed:Boolean,entryTapPending:Boolean) 保留等待 timeout。
- Adapter:522–556 原最终 READY 接缝：workflow 提供真实 card candidate 及原 exact command owner 判定；card.tree.window 与当前 window/root、commandId、captured lease.taskId、isAiReplyUiOperationOwned/isBoundAiReplyUiOperationOwned、ownsCardListRequest 三元一致才 cardCommandConfirmed；已提出 card command 或 card candidate 但不确认须立即拒绝，不能 fall through。原 browse/privateSearch 条件及窗口末尾重验保留。:2488–2489 原 reserve 与 :2515 receipt 后 finish 使用同一个 request.id，:2552 signature 仍 controlPath/labelPath/controlBounds/tapBounds 原顺序；不复制签名或 request owner。
- MomoGesturePageReadinessInspector:40/52/208/217/222 confirmedSayHiCard 默认 false 仅来自实际结构证据，并经原 bound child 关联；PopupInspector:309/387/405/421/431 及 CandidatePolicy:130/142/171 消费同一 confirmed fact，保留旧 Activity 仅其原安全启发式范围、显式 dialog/未知 dismissable 阻断与原评分。shared popup/READY 不得自行构造卡片写授权。
- Adapter:871–876 unified entry 的 card child proof 为当前 G 原 flow waiting phase + fresh ready target + same/current window，非 Activity 名称；:2091 起、:5444、:5597 起按实际结构等待/恢复/状态。不改 B-10/B-11/B-18 门。
- Runtime:3157 正常已持权且 verifiedEntryCardTransition 时，只有 Activity 非空才调用原 ensureAndroidRecoveryReady；空 Activity 仅准备精确命令，最终派发仍原窗口/目标/命令/lease/遮挡校验；真实 checkpoint recovery 继续原 READY。07B-1 原“所有 entry card 先 READY”描述由此纠正，不扩大为所有 child 或 recovery 的豁免。B-29 视频结构路径保持独立，不迁入 G。本次不核销 B-29 CI/真机。

### 3. 生产宿主剩余接线裁决（与现有切线合并，不重建 owner）

A=app/src/main/java/com/freedom/adapters/social/momo/；B=business/src/main/kotlin/com/freedom/features/aireply/。以下部分引用 7405e6b 旧锚点以对应 07B 材料；最终源定位用本轮 current blob/精确名称而非旧绝对行号。

- 平台组合：现有 MomoSocialAdapter 先创建 browse/chat/session/message shared 组件，再创建同一 MomoReceivedGreetingsWorkflow，独立 checkpoint store 从 MomoSessionAdapterComponents 挪入 workflow，由原 repo 注入；共享唯一 sampleStore/contactIdentityManager/inboxIdentity/sequence 不搬。Adapter 内部以 ReceivedGreetingsPagePort 暴露 receivedGreetingsPagePort，AppCompositionRoot 原单个 adapter 构造后明确注入 Runtime，原 adapter 不再实现专属 port。workflow 持有原专属状态/快照 coordinator，原 init restore 只执行一次；注入只读窄能力或实际 shared owner，不传整个 Runtime/Adapter，不创建第二 gateway、gesture、OCR、sample 或 scheduler。原 :315–338 readiness callback 等共享依赖在实际调用前必须已初始化。
- list fingerprint：原 Adapter:4509 isReceivedGreetingsListConfirmed 只是 isReceivedGreetingsListStructureVisible 的结构别名，原 :4526–4533 raw root/当前窗口双校验；与 :647、:8365/8373 私聊 identity return 的保护归 shared/page/MomoReceivedGreetingsSurfaceFingerprint。第三方页面未来仍存在，不能因退役删除原识别、NON_CHAT 和写拒绝事实。原 listWindowIdentity 字段不变。:1586–1628 公共导航 scanner/拦截诊断沿 R2-02；不把通用观察和历史诊断删作业务。
- identity：原 Adapter:7949–7954/8887–8889 四个招呼 pending gesture 条件抽到 workflow.isNavigationGestureBusy():Boolean，保留失败与原日志单独 sayHiGestureInFlight 值。:5125 greetingIdentityChildCurrent 在 :7965/8053/8151/8233/8396/8407 的同一共享 child 接入：非 G 原 true；G 必须 pendingGreetingDetailIdentityAnchor === anchor && greetingRowVisitCurrent()，由原父访问提供 ownerCurrent，不能用 equals 或回调时重选目标。Components:177–198 ObservedDetailIdentityAnchor namespace GREETING_DETAIL vs OBSERVED_DETAIL 保留原 hash 字节和顺序；父访问提供原 namespace/原 header predicate（G matchChatHeader，P extractChatPeerName==normalizeIdentityDisplayName），shared 执行不改。:7576 finishGreetingDetailIdentityRecheck 原子事务验证返回后、公共 snapshot 前调用。
- 读取/生命周期：旧 Adapter:7578–7593 dedicated-list guard 归 workflow，返回原 placeholder 或 null；公共 inspectChatPage 非空时清 observedOcrPageTree 并 return，否则正常 scanner。:7847–7855 原 positionMemory.observe(result) + 变更日志归 workflow.onChatPageObserved(result)，调用位置早于共享 detail snapshot 更新。:8634–8688 lifecycle 保留统一入口，仅在原位置调用 workflow.resetRunState、positionMemory.beginRun、rowTapClickEvidence；同步/异步、异常处理和先 row 后 sample 的顺序不变。原共享诊断 reset 和 archive begin/finish 留原 owner。
- 样本：原 Adapter:8980–9001 shared persistChatSample 每次传原 rowKeyHash、identityStatus（后者即使未选行仍返回 selectedStatus.name），workflow.sampleAttribution(): Pair<String?,String?> 提供原两值，不擅加 active 条件。SampleStore:379–387/486–487 greetingRowKeyHash/greetingIdentityStatus 历史 JSON 字段不改；未来退役仅断 provider，旧 schema 保留。recorder 注册于唯一 sessionComponents.sampleStore 建成后、首次 beginRun 前；同一 synchronized monitor 执行 run scope（当前 File、原 onArchiveWriteFailure、runAcceptingRecords 门）、reset :159、summary :721/737–739/776/832。沿用 07B-02 的 100 上限、签名、fd.sync、回滚、本地隐私；不另建 archive/lock/thread。
- Watcher：B/MomoPageObservationCoordinator:55–62 既有 ReceivedGreetingsPageArrivalWatcher 与 :167–177 forwarding/reset 从共享观察迁到既有 G observation；Runtime/I 注入原 observationCoordinator::scheduleReadOnlyObservation、fallback/snapshot callback、retryDelay/maxRetries/fallbackDelay；不另注册 channel，公共 full/region/explicit timer/pending purpose 保持；同顺序 cancel watcher。PageRecoveryVerificationGate 专属 proof 按 R2-06，shared keyed gates 保持。
- Runtime 剩余片段：2058–2198 原 private startup/pairWake 优先、completion return hold、inboxReturnCandidate→verify handoff→失败保存 inspection 后 return、非候选 reset、suspended private checkpoint 优先保留 I；公共 pendingNavigationSourceResult 只证明导航归属，不证明 recovery。currentEntryCardEvidence 首门 run、非 user/return/send/draft/control、CONFIRMED_PAGE、目标包、NON_CHAT、publishedRunGeneration=current 后才 07B-02 原 owner/route。旧 3014–3138 active shared recovery 只排下一观察，否则原 start(UnifiedRecoveryVerified)；原 hasSendReadObligation 优先 draft/遍历；draft pending 的 G control recovery 原 read+retry，I pairWake 等待；G 无 lease PAUSED 只读，P 原 claim；离开 detail invalidate 的 activeGreetingDetail 否决保留。旧 7050–7263 private identity、history/observed route 留 P；7400–7449 shared draft retry 保持 700L*计数、两次、retryGeneration/visit/sessionActionGeneration/AI/fresh same-window 与 trace/cancel；7500–7530 private durable request-key link 留 P。以上补 07B-02 所列实际间接片段，不搬 shared read/draft timer。
- 对本轮目标接口的已知生产 direct consumer 全量精确索引见台账；共享 generic/member 迁移保持 R2-02–06、07A、07B 原实际源证据，不把历史 diagnostic/task-id 字符串机械当活跃依赖。无直接命中不证明无间接依赖。当前不能声称 JVM 语义签名或仓外消费者闭合。

### 4. 原八阶段计划恢复（现行，取代擅自扩展的规划）

| 阶段 | 状态 |
|---|---|
| R2-01 | 基线与职责归属：完成 |
| R2-02 | 公共导航与弹窗：完成 |
| R2-03 | 公共资料页与身份采集：完成 |
| R2-04 | 公共消息读取、OCR与会话：完成 |
| R2-05 | 公共AI回复、草稿与发送：完成 |
| R2-06 | 任务交接、恢复与状态归属：完成 |
| R2-07 | 混合职责拆分与依赖闭合：本次补齐退役设计和静态接线证据 |
| R2-08 | 架构冻结与正式施工任务书：待执行 |

用户要求恢复原任务，不增加阶段。原擅自扩展的 R2-09～11 规划取消；原有有效材料保留，退役设计归 R2-07，架构冻结、跨文档冲突定稿、测试/工程检测正式施工任务与最终交付条件归原 R2-08。不得再次拆分阶段或将 Chat 的架构裁决交给 Codex。

### 5. R2-07 最终退役清单与静态依赖闭合

设计收尾基线 PP-DEV 63fae69ed2201018445c0b891a5c7829048f5c70；实际生产源码仍为 6757a837ead2206bc01fb5a8352713fe2851183b 的 B-29 后树。此前 07A、07B 的阶段性 PARTIAL 描述均为历史记录，不是当前阶段结论。现行以本节和更新后的原台账为准。

- 原 LEGACY-RETIREMENT.tsv 45 条记录修正并补齐为 **1059 条设计裁决**：原记录、R2-02～06 已有 110 条精确符号裁决的归并、四宿主 860 条旧位置的逐项处置、37 项命名的命名时序/路由常量及 B-29/样本/watcher 的新增显式接线。条目包括保留与迁移两类，并非 1059 个需要删除的独立实现；重叠的早期合同与宿主记录是互相校验的同一迁移，不重复施工。860 个旧声明均在当前源码匹配实际声明文本；这是文本锚点，不是编译器 AST。旧 host 索引的 blob/行号作为历史定位，现行锚点以退役表为准。
- 30 个专属文件均具备明确原路径及目标路径；其中 130 是测试专用：MomoReceivedGreetingsProtectionTest:3759 起 MomoSayHiNicknameClickHitPolicyTest 的 8 项原正负例，business_capability_evidence.json:171/1486 明确登记。原策略与测试随业务包迁移，不新增生产调用、不删测试；旧路径仅在接线切流后退出。119 不在 30 个专属整文件搬移对象中；旧台账对其整文件迁移错误已纠正，共享 raw-root/full-list/subtree fingerprint 永久保留于 shared/page；独有行/卡片检查归 G。
- 原 HOST-SYMBOL-INDEX 的 53 项混合/组合主干（17 Adapter + 36 Runtime）不得整函数盲搬；按 07B-1、07B-02、17 条 BRANCH-CAPTURE 与本主台账明确的切线删除旧专属分支并保留共享主干及原顺序。七个构造回调在 AppCompositionRoot 的真实接入点为 1015/1067/1093/1099/1116/1122/1164，保留原签名和 callback 语义，仅按 R2-05 既定来源合同改接。旧共享字段 receivedGreetingsQuietTask/Generation/UserActive 留原共同交互权威；原 shared read-only navigation source、共享页面拒绝事实、个人访问终止超时、消息 Tab 与身份点击共用时序常量不得因名称随招呼删除。B-29 新 cardListRequest、精确 command/window/target signature、resolveConfirmedForeground、confirmedSayHiCard 等接线一并进入清单，禁止退回旧无参授权或 Activity 强制否决。
- 更新既有 BUSINESS-INTEGRATION-MANIFEST 的 20 类明确接入。正式独立化中保留 task、route、policy、lease、recovery、store、watcher、golden suite 的有效注册，只把原实现移至目标 owner 并改调用；实际下线才在独立授权的临时实验中先断新 admission，原 unknown send 只读核实、在途 generation/lease/callback 安全失效，再断明确接入、移除专属目录；历史 schema、其他业务、共享安全仍存在。不得把历史日志字符串、旧 archive reader 或第三方页面识别当成待删除活跃调用。
- 继承生产覆盖 456 项（454 份文本，2 PNG），92 名称/101 命中路径/4,118 命中行、43 项端口调用；本轮实际补读完整 Git 树中 **45/45 份 Kotlin/Java 测试文件**，27 份有本轮定义的招呼或共享目标名称命中、18 份无该范围命中。FIXTURE-REFERENCES.tsv 保留原历史逐行证据并追加 45 条现行 blob/符号:行号索引。实际直接 ChatPagePort fixture：RuntimeProtectionTest 11569/12092，PrivateMessagesGoldenClosureTest 6646，ReceivedGreetingsGoldenClosureTest 186/1188/1819，BusinessTaskAuthorityProtectionTest 290；同一 fixture 继续实现其原共享 ChatPagePort 并明确实现 ReceivedGreetingsPagePort，原专属 super<ChatPagePort> 两处改 super<ReceivedGreetingsPagePort>（Private 6965、Greetings 1847）。RuntimeProtectionTest、PrivateGolden 的所有现有 Runtime 构造均以原 fixture 实例同时明确注入原共享 port 和新专属 port，保持每一场景的默认拒绝和模拟回调。生产 AppCompositionRoot 原组合保留唯一 adapter/workflow 实例。其余测试保留原断言，按实际索引及冻结落点改 import/fixture；工程 rule 的正式目标与施工批次在原 R2-08 统一定稿，不拆新阶段、不删已有保护。
- 退役验收必须区分两种结果：独立化施工是迁移成功、旧位置零活动调用、正常业务完整；产品下线实验是专属目录与外部接入点物理移除、无 G 活动写入/恢复/回调、私聊与浏览仍完整。此时只核销设计清单及限定静态依赖证据；尚未实际执行任何移除、生产修改、Kotlin/Gradle 构建、CI、真机或隔离实验。无法获取本地 checkout，未获得 JVM/IDE 语义引用图或生成/仓外消费者证明，不能宣称物理删除已经成功，或保证全部隐式引用消失。R2-08 最终冻结仍须如实检查这些边界及两套设计的明确冲突，不允许把未知语义决策包装为 Codex 施工约束。

**R2-07：DESIGN_CLOSED / STATIC_REFERENCE_REVIEW_COMPLETE / BUILD_AND_DELETE_NOT_RUN。下一步仅原 R2-08「架构冻结与正式施工任务书」。** 本次没有实际进入 R2-08；不修改其他任务、生产、测试、规则、默认配置或历史数据。
