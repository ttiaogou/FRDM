# BIR-01-R2｜Chat 源码复审与架构裁决（阶段性证据）
 
状态：PARTIAL / NOT_FOR_IMPLEMENTATION。不是 Codex 的新审计任务或代码施工授权。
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
