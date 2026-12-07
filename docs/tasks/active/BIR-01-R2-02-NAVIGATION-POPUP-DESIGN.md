# BIR-01-R2-02｜公共导航与弹窗事务设计

状态：DESIGN_SCOPED_COMPLETE / NOT_FOR_IMPLEMENTATION。源码锚点 PP-DEV `a416f66c6a8283e7d00216c6e9ca01b1ec984d73`（R2-01 之后无生产源码变更）。本文件是 Chat 的具体设计裁决，不是独立施工授权；R2-07 负责余下仓内引用/fixture/装配全量闭合，R2-08 冻结施工批次。未执行代码迁移、编译、CI、真机。原 R2-01 分类是当前源码分类，不用目标位置反写当前实现已经独立。

## 1. 最终职责与目标物理位置

以下 A = app/src/main/java/com/freedom/adapters/social/momo/，D = app/src/main/java/com/freedom/adapters/accessibility/android/，B = business/src/main/kotlin/com/freedom/features/，C = app/src/main/java/com/freedom/app/。

公共导航唯一平台执行 owner 为原 MomoNavigationController，迁入 A/shared/navigation/MomoNavigationController.kt；公共返回稳定采样和重试 gate 同目录。公共导航不拥有业务列表遍历、任务切换、目标联系人、业务回执或调度；不是新建全局导航中心。执行入口、业务结果确认、已存在的 NavigationTransactionPolicy 三个层次不互相替代。物理回执只证明动作事实，不代表目的页面到达。完整事务由共同物理执行机制、原有独立来源/目的页验证和独立访问状态构成。现有父子事务所有权不变。

公共弹窗唯一 Momo 检查与物理关闭证据 owner 为原 MomoPopupInspector，迁入 A/shared/popup/MomoPopupInspector.kt；通用候选、安全预算及重试计量同目录。现有唯一主动关闭调用为账号浏览 AndroidAccountBrowseWorkflow；AI 资料页和手势 READY 当前仅消费检查/阻断证据，不为它们新增自动关闭、准入或动作旁路。通用物理关闭证据复用，主动关闭仍在已有获准父事务中执行。将通用 PopupEvidence 从账号浏览接口文件抽出至同 business 模块 B/shared/popup/PopupEvidence.kt，使公共检查器不反向依赖浏览业务；此为证据契约移位，不增加 Gradle 模块或第二状态 owner。

独立业务的物理组件事实留在 A/receivedgreetings/。本阶段新增的目标文件仅由原有方法/字段拆出，不新增同职责实现；无空目录。规范冻结、手势唯一执行、现有指纹、参数、业务顺序、存储/日志语义均不改。

## 2. NAV-01：物理返回与公共目标检查

### 2.1 明确迁移与接口

A/MomoNavigationController.kt:19–267 整类迁入 A/shared/navigation/MomoNavigationController.kt，保留 Config、findClickableNodeForLabel、findClickableHomeTabContainer、findClickableAncestor、isVerifiedHomeTarget、ReturnSource、ReturnTarget、returnTarget 及所有原节点 recycle 行为；配置唯一来源仍是 MomoSocialAdapter.createDefaultConfig。无需新增 controller。

将 A/MomoSocialAdapter.kt:6862–6917 的 findPageReturnTarget、submitPageReturn **完整实现**迁入这个现有类，签名保持：
- findPageReturnTarget(source: ReturnSource, window: WindowRef): ReturnTarget?
- submitPageReturn(target: ReturnTarget, commandId: String, ownerCurrent: () -> Boolean, sourceCurrent: () -> Boolean, onResult: (ActionDispatchFact) -> Unit): GestureSubmission

原类构造增加只读依赖 accessibilityGateway: AccessibilityGateway、gesturePolicy: GestureApi、freshSnapshot: (WindowRef) -> AccessibilityTreeSnapshot?、resolveReturnSlot: (ReturnSource, WindowRef) -> ScreenRect?、greetingReturnMatcher（见下）。保留 context/dp/config。MomoBrowseAdapterComponents（:39–69）是唯一构造点，增加这些构造输入；在其已创建 pageInspector 上绑定 resolveReturnSlot：DETAIL/LOCATION 使用原 rootAccess.withActiveTargetRoot、actual==window 检查后调用原 inspectDetailReturnSlot / inspectLocationReturnSlot，其他来源不调用；不移动或复制 pageInspector 335、1052 的算法。MomoSocialAdapter:252–263 传入原 accessibilityGateway、gesturePolicy、rootAccess、freshSnapshot = { window -> freshMediaSnapshot(window) } 和专属 matcher；lambda 延迟执行，初始化时不调用。

freshMediaSnapshot（Adapter:6919–6932）仍由现有唯一快照实现提供，因 6937、6947、6964、6983、7006、7130、7158、7204、7293、7331–7350、7412、7437 的媒体读取/相册消费者共用；本批不搬入导航或复制采样。禁止以只读旧 snapshot 替代实时重读。matchesLiveReturnWindow（D/AndroidAccessibilityGateway.kt:55）当前仍为共享窗口比较函数，本批通过原函数复用，不改其判定或另建实现。

MomoSocialAdapter 删除原两个方法实现，暴露唯一只读组件引用 internal val pageNavigation get() = browseComponents.navigationController（无新增状态）；Adapter 内所有调用改 pageNavigation.findPageReturnTarget / pageNavigation.submitPageReturn，原 return@submitPageReturn 标签保留。C/AppCompositionRoot.kt:1219–1220 改 momoSocialAdapter.pageNavigation::findPageReturnTarget、::submitPageReturn；D/AndroidAccountBrowseWorkflow.kt:3、86–90、3310–3350 只更换导航类型 import，原注入函数签名和业务阶段逻辑不变。不要保留旧方法转发层。类移动后仅修正 package/import，禁止保留同名旧类或 typealias。

### 2.2 招呼返回专属结构事实（100 的混合成员拆分）

A/MomoNavigationController.kt:141,147–221：ReturnSource 保留 8 个原 route tag，包括 GREETINGS；它是明确登记的来源路由标记，保持原 source.name 日志及现有 caller 语义。未来退役仅在显式接入清单中移除 GREETINGS 标记及 matcher 接线，不在公共导航中保留专属执行逻辑。

把原 189–195 GREETINGS 的 **完整**专属谓词移至 A/receivedgreetings/MomoReceivedGreetingsReturnTargetPolicy.kt。公共类内增加不可变 ReturnCandidateFacts（node: AccessibilityNodeSnapshot, parent: AccessibilityNodeSnapshot, grandparent: AccessibilityNodeSnapshot?, leftHeader: Boolean, siblings: List<AccessibilityNodeSnapshot>）；公共通用门禁 153–181 原样执行后，GREETINGS 唯一分支委托 greetingReturnMatcher: ((ReturnCandidateFacts) -> Boolean)?。静态 returnTarget 增加最后一个可空参数，默认 null；GREETINGS 严格返回 matcher?.invoke(facts)==true，未注册绝不匹配；构造的实际 controller 显式传入此 matcher。专属 object.matches(facts) 只执行原 button+空 ID+leftHeader+toolbar/appbar+标题正则+两个资源 ID 同级证据组合，资源前缀用 node.packageName 原值，不查询新数据、不做授权。原 regex “收到的招呼(?:\\s*[(（][0-9]+[+]?[)）])?” 原样复制。CHAT/PROFILE/IMAGE/DETAIL/VIDEO/LOCATION/INTERCEPTION 原分支不改；共同唯一候选判定 singleOrNull、完整树、窗口、父子包/路径、边界与可见可点击校验都在共享层，业务谓词不能跳过。

生产构造时从 MomoSocialAdapter 传入 MomoReceivedGreetingsReturnTargetPolicy::matches，公共类无招呼包 import。MomoPageObservationProtectionTest:184–195 涉及 GREETINGS 的静态调用显式传该 matcher；再在同一测试方法补充未注册 matcher → null；原 profile/greeting/card/重复候选断言均保留。其他 ReturnSource 测试无需 matcher。未来去除招呼模块时 matcher 删除、参数未注册为 null，不能改成宽松默认。

### 2.3 执行事实与全部已核实入口

Adapter：584 IMAGE 可用性探测；674 PROFILE；713、798 附近目标/派发（nearbyReturnSource:718）；4461、4467 招呼详情 CHAT 返回；4927、4953 共享资料页 PROFILE 返回；5698、5707 招呼列表 GREETINGS 完成返回；7546 INTERCEPTION 物理组件证据。外部浏览：Workflow:3310–3350 IMAGE/DETAIL/VIDEO/LOCATION → 同一注入的 controller；AppCompositionRoot:1219–1220。Adapter:1122、1131、1136 底部标签定位和 Components:58 popup clickable ancestor 继续引用同一个 controller。不要将近邻/浏览的目标阶段、私聊/招呼资料页回调、拦截后续行为合并到公共 owner。

submitPageReturn 逐句保持原：GestureTerminalReceipt(commandId,ownerCurrent)；缺 live window/owner 不现行/原窗不符/旧 generation/无法 captureContext 均返回原 DEFERRED_NOT_READY 并按 receipt 唯一通知；90L、NAVIGATION_ENTRY、命令ID、中文描述原样；dispatch 时必须 receipt.isPending(commandId) && sourceCurrent() && 当前重新定位 target 完全等于原 target；runCatching 和 REJECTED/claimResult/claimSubmission 时序不变。原函数不以系统 BACK、ACTION_CLICK、固定坐标或旧候选替代。调用方继续独立判定实际目的地并持有 lease/phase/callback epoch/回执；B-10 现有 PersonalVisit 导航账本和同窗新代次证据保持，不能只按窗口 id 或 Activity 重绑定。

## 3. NAV-02：共用稳定样本与重试 gate

- A/MomoSayHiListReturnConfirmationPolicy.kt:7–50 → A/shared/navigation/MomoReturnStabilityConfirmationPolicy.kt；类名一并改为 MomoReturnStabilityConfirmationPolicy。构造 defaults 2 / 500L、require、observe/reset、三个可变字段和 synchronized 原样；相同窗口但采样间隔不足时原行为是计数回到1，不能改为忽略样本。绝不共享实例。
- A/MomoCompletionBackRetryGate.kt:4–63 → A/shared/navigation/MomoCompletionBackRetryGate.kt；保留类名，内 confirmation 改用新类名，timeoutMs、submittedAtMs、mayRetry、maySubmitProfileBack 的 acceptedAttempts/forwardFromDialog/sameSourceWindow 分支、invalidateSamples/reset 完整移位。
- 生产实例：Adapter:385 completionBackRetryGate、398 sayHiDetailBackReturnConfirmation、399 sayHiDetailBackRetryGate、400 sayHiRestoredReturnConfirmation；Components.ProfileCapture:369 profileBackRetryGate；ImageSendTransactionController:30 navigationSourceProof；ReceivedGreetingsEntrySearchController:29/32 edgeConfirmation/retryConfirmation（不同构造参数不合并）。每个原宿主继续拥有并清理自己的实例；没有第二份 gate。
- 测试：MomoReceivedGreetingsProtectionTest:744、3008–3057；MomoIdentityProfileRecoveryTest:809、1185、1206；更新 import/类名但保持原正负断言、时间值、实例互斥。
- 退役同批移除旧路径/旧类名，无兼容 alias。ProfileCapture 移位由 R2-03 完成，此批仅依赖 import 更新，不能顺手改变资料页状态。BIR-LEG-125 原有“共享不删除”语义继续成立。

## 4. NAV-03：导航结构取证拆分（128）

MomoSayHiNavigationEvidenceInspector 同时扫描招呼入口、右上角候选及消息拦截开关（原 :112–194），不是招呼独占。目标 A/shared/navigation/MomoNavigationEvidenceInspector.kt：保留唯一遍历、maxCandidatesPerGroup=16、textValues、最近可点祖先、节点路径与行带几何、排序、distinct/take、比例、日志格式与结构键顺序。三项具体 token 集由现有 MomoSocialAdapter 组装传入，不由公共层反向导入招呼业务。constructor：maxCandidatesPerGroup:Int=16, entryLabelTokens:Set<String>, relatedLabelTokens:Set<String>, toggleLabelTokens:Set<String>（后3个无隐式业务默认值）；实际装配传 entry=setOf("收到的招呼"), related=setOf("列表","list"), toggle=setOf("拦截","屏蔽消息","消息拦截")，前两组由 A/receivedgreetings/MomoReceivedGreetingsNavigationEvidencePolicy.kt 的只读常量提供，最后一组归现有 MomoInterceptionRecoveryPolicy 或同文件内既有拦截平台事实的唯一常量；本批不改拦截执行逻辑。原 lowercasing/contains 条件保持，空 entry token 集意味着无 entry 候选，不影响 toggle 扫描。公共类去除三组原常量。记录前两组为业务解除接入项。

具体变更：
- 原 :15–40 MomoNavigationTargetEvidence 保留类型名，字段 hasReceivedGreetingsLabel→hasEntryLabel、hasListRelatedLabel→hasRelatedLabel、relatedToInterceptLabel→relatedToToggleLabel。:42–60 MomoSayHiNavigationEvidence→MomoNavigationEvidence，receivedGreetingsEntryTargets→entryTargets、interceptLabelNodeCount→toggleLabelNodeCount；topRightActionTargets/toggleTargets、structuralKey 的顺序/分隔符保持。
- :69–86 describeNavigationCandidates/formatBounds 保留在公共 inspector，日志字符串 listLabel/interceptRelated 保持旧诊断合同，不根据重命名改日志；:112–272 inspect/私有 helpers 完整归公共类，应用上述字段与 token 参数替换，其他逻辑不变。
- :89–110 describeSayHiRowTargetRevalidation 迁至 A/receivedgreetings/MomoReceivedGreetingsRowNavigationDiagnostics.kt 的 object，同方法签名和日志字符串；使用共享 inspector.formatBounds（传 formatter: (ScreenRect)->String，调用方传现有 inspector::formatBounds），不复制几何格式函数；NodeTreeIndex/NodePath/row/target 仍只在业务诊断方法中使用。公共 scanner 不引用 MomoSayHiListRow/MomoSayHiTapTarget。
- Adapter:339 改实例名 navigationEvidenceInspector，:1584–1624、:2802–2807、:5973 保留原调用与节流/去重/日志语义，:2305、2306、2516、3335、3511 直接改新实例；:3529 调用专属 diagnostics。lastSayHiNavigationEvidenceSignature（372）、lastMomoNavigationEvidenceAtMs（373）仍是 Adapter 唯一采样节流与诊断状态，现有 resetReceivedGreetingsRunState:8624–8625 清零行为不变；R2-07 会将其重置接入归位，不新增全局状态。
- MomoReceivedGreetingsEntryTapPolicy.kt:31、41、44 改类型及字段；标签/禁止动作/同树唯一祖先/屏幕几何等判定不改。MomoReceivedGreetingsProtectionTest:388、1507、3373 构造改明确 token 三组，3391–3472 改字段，原证据值不变；补充在同一类的无 entry token、仍保留拦截 toggle 的负向用例。
- 旧类 MomoSayHiNavigationEvidenceInspector、MomoSayHiNavigationEvidence 整体退役，不能留旧 DTO/重复树遍历。工作流导出 .github/workflows/export-pp-source-txt.yml:74 精确替换旧名称并纳入两个专属新文件，历史报告路径不回写。

## 5. POP-01：公共弹窗事实、扫描与安全重试

A/MomoPopupCandidatePolicy.kt:11–176、MomoPopupInspector.kt:14–664、MomoPopupSafetyRetryPolicy.kt:8–54、MomoPopupScanDepthPolicy.kt:4–10 迁入 A/shared/popup/，保持类名和唯一实现。A/AccountBrowseAndroidModels.kt:50–62 的内部 PopupInspection 整个类型迁至 A/shared/popup/PopupInspection.kt（其他 AndroidModels 留原处）。该类型保留短期 Android 节点句柄、所有字段、默认值和回收规则；不向 business 或 workflow 暴露原始节点。

MomoPopupCandidatePolicy 的通用 :14–74、:93–124 原样保留（真实 Dialog/Popup/BottomSheet、几何、critical、advertising、关闭文字/资源、聊天内联卡、Freedom 自有悬浮窗）。招呼专属 deck 的 :12、:77–88、:126–132 拆至 A/receivedgreetings/MomoReceivedGreetingsCardDeckFacts.kt。该 object 仅含原 stack ID、原精确已知 ID 集及纯函数 classify(activityClass:String?, inherited:Boolean, viewId:String): ExpectedContentFacts。ExpectedContentFacts（inside:Boolean, knownStructure:Boolean）定义在公共 MomoPopupCandidatePolicy 内；专属函数 inside = activityClass==原 CARD_ACTIVITY && (inherited||viewId==原 STACK_ID)；knownStructure = inside && viewId in 原 EXPECTED_CARD_DECK_VIEW_IDS。无 Activity/窗口新确认、无动作授权。公共默认 facts=(false,false)；没有招呼策略时不抑制任何候选。

MomoPopupCandidatePolicy.candidateScore :134–160 改参数为 (insideExpectedContent:Boolean, knownExpectedStructure:Boolean, dismissable:Boolean, dialogClass:Boolean, centeredOverlay:Boolean)。保持原优先序：dismissable 且非已知结构→原 structuralCandidateScore；真实 dialog→原 dialog score；centered 且非 inside→原弱几何 score；否则0。isExpectedDeckCandidateSuppressed :162–176 改为 isExpectedContentCandidateSuppressed(insideExpectedContent, knownExpectedStructure, dismissable, centeredOverlay, dialogClass)，等价为 inside && !dialog && ((centered&&!dismissable)||(dismissable&&known))。不因新参数而添加任意“忽略弹窗”开关。

MomoPopupInspector 构造追加 expectedContentFacts: (String?,Boolean,String)->ExpectedContentFacts，缺注册时返回 false,false。Components:58–62 传入 Adapter:252–263 的专属 MomoReceivedGreetingsCardDeckFacts::classify；公共 Inspector 不导入招呼业务。Inspector :54–60 SafetyPendingNode 的 insideExpectedSayHiCardDeck→insideExpectedContent；:375–388 用原 currentActivity、inherited、viewId 一次计算 facts；:415–434 使用 facts 两个布尔值；子节点继承原 inside 值，仍遍历全部后代。:35–46 SafetyInspectionResult.expectedCardDeckCandidatesIgnored 的历史诊断字段名、计数和 Adapter/Readiness 日志原样保留。:62–304 inspect/文本/安全关闭查找、:305–609 完整安全扫描除上述事实输入外原样，:610–664 节点 recycle/边界/预算不改。保留节点数、深度默认48、800ms、全部 incomplete stopReason、完整性/多候选/其他窗/critical/allowedClose 约束；真实 Dialog、未知 dismissable 后代绝不因为 deck 被忽略。MomoPopupSafetyRetryPolicy 仍是 Components:63 的现有诊断实例，Readiness:61/79 调用不变；activeWindowKey/incompleteAttempts/lastIncompleteAtUptimeMs 原样，封顶不等于不再重试，不授予写权。

Readiness:48、61、79 只更新 import；:52 CARD_ACTIVITY 的专属诊断分支、:219 招呼卡片结构检查仍为原业务接入，R2-07 集中归位；本批不得修改页面指纹及 READY 判定。Profile 回退 :4387、4846 仍共享 Inspector；B-11 dialog.h 无已证实关闭控件时只读重检；不可扩大 popup allowedClose 作为 profile 专用自动关闭许可。

## 6. POP-02：公共物理关闭证据和现有关闭事务

B/accountbrowse/ports/SocialBrowsePort.kt:71–108 的 PopupEvidence 整类原样移入 B/shared/popup/PopupEvidence.kt，方法 hasSafePhysicalClose、matchesSafePhysicalClose、所有字段和默认值不改。SocialBrowsePort 仅 import 新类型（inspectPopup/isSafePopupCloseCurrent/inspectExternalPopup 接口保持）；Adapter、D/AccountBrowsePopupExecutor、其他已验证引用按新类型 import，不增加 typealias 或重复证据类型。

将 Adapter:1192–1255 的 popupEvidence、inspectPopup、isSafePopupCloseCurrent、inspectExternalPopup 的实现归现有共享 MomoPopupInspector（没有第二 inspector）。Inspector 构造补充 rootAccess:AndroidActiveWindowRootAccess、accessibilityGateway:AccessibilityGateway、targetPackage:String、latestDialogWindowObservation:()->AndroidDialogWindowObservation?，由 Components 和 Adapter 原依赖传入；原 Rect.toScreenRect 和 safeString 使用同等无状态表达式直接内联在投影方法内（Rect(left,top,right,bottom)→ScreenRect；runCatching getOrDefault），不修改 Adapter 的其他消费。三种对外方法签名保持；Adapter 的 SocialBrowsePort overrides 成为明确合法的一行端口接线至 browseComponents.popupInspector（不是旧并行实现），旧 private popupEvidence 删除。外窗证据仍不含 container/close/geometry，不可转成手势许可；所有 rootAccess 范围和 finally recycle 原样，isSafePopupCloseCurrent 完整保留 exact window/targetPackage/otherDialog/windowPresent/expected.matchesSafePhysicalClose/fresh allowedClose scan/currentGestureWindow/isWindowCurrent。B-18 绑定 pending command 的门禁位置仍在统一 gateway 与 workflow；公共 inspector 不拥有 pending command，不执行手势。

D/AccountBrowsePopupExecutor:1–36 是当前唯一主动关闭选择器；将其单一无状态决策实现原样迁至 A/shared/popup/MomoPopupClosePolicy.kt（类名 MomoPopupClosePolicy），Decision 全部变体、判断顺序及 delay 不变；输入使用新公共 PopupEvidence，不引入其他业务的状态。Workflow:98 初始化同一实例；743–782 Decision 分支类型改名。保留 Workflow.handleMomoPopup:681–末（从最新文件读取完整方法）；该方法拥有浏览父任务的阶段、回执、既有重试/调度和停止行为，**不拆出独立自动关闭调度器**。AccountBrowseNavigationExecutor.createCoordinateTap 仍为浏览既有命令构造器，不借本次更换它或统一两种原本不同的 tap 描述/反馈/显示边界。未来其他业务如果存在真实主动关闭消费者，调用公共检查、证据及决策；现阶段不把未授权自动关闭接入 AI/附近。

状态表：
- AccountBrowseSessionState.kt:91–97,171–177,387–407,411,453–459 持有七个 popup 状态及退款/重置；继续唯一 owner，原 phase/回执由 Workflow 驱动，不能复制到公共 inspector。
- Workflow:279 pendingPopupClose Pair<String,()->Boolean> 是 activeBrowseGestureRequestId 附属证据，不是新 lease；281–284 inspectBoundSafetyClose 精确 commandID，:296–307 invalidateBrowseCallbacks 清理，:816–857 创建/终结。AppCompositionRoot:604→Gateway:497 是唯一既有 B-18 专用当前绑定关闭检查。不得改普通 READY 或扩张 allowlist。
- Workflow:685–711 关闭后必须重新扫描；未派发退款，已接受/完成只进入等待目的验证，UNKNOWN 不重放，critical/no-safe/exhausted 只读等待；保留原全部间隔、次数、日志、touch/phase/generation/epoch/currentWindow/current command guards。
- MomoPopupInspector 与 MomoPopupClosePolicy 无跨事务可变状态；MomoPopupSafetyRetryPolicy 是诊断计量而非关闭尝试预算。区别状态与实现共享。

## 7. 工程合同与原有测试（仅在正式施工同批同步）

具体已核实文件及定位：
- app/src/test/java/com/freedom/adapters/social/momo/MomoPageObservationProtectionTest.kt:137–147,183–196,219–228：公共 returnTarget 原 IMAGE/PROFILE/GREETINGS/INTERCEPTION 及负向结构/窗口测试。新增未注册 matcher 负例到同方法。
- MomoReceivedGreetingsProtectionTest.kt:388,744,1507,3008–3057,3372–3472：入口、稳定样本、导航证据；不得改弱断言；上述无 entry token 负例合并原测试类。
- MomoIdentityProfileRecoveryTest.kt:809,1185,1206：共享 gate；同文件现有 B-10 personalVisitActivityTransitionRequiresExactNavigationAndFreshDestinationForBothAiParents 必须保留。
- MomoPrivateFollowUpRecoveryTest.kt:1263–1491 以及同文件后续 popup retry/depth 测试：原通用/招呼 deck/聊天内联卡/真实 Dialog/未知后代/critical/广告断言，改为先调用专属 classify 再传公共 score；所有原测试输入及预期不变，增加未注册 facts=false,false 时不压制真实 dismissable/dialog 负例到原类，不增加测试文件。
- business/src/test/kotlin/com/freedom/features/accountbrowse/BrowseGoldenClosureTest.kt，PrivateMessagesGoldenClosureTest.kt、ReceivedGreetingsGoldenClosureTest.kt：保持业务闭环，所有原测试必跑，公共动作归位不允许改变业务行为。
- tools/architecture/test_page_observation.py:418–421 把原 adapter submitPageReturn 实现切片定位替换成新 controller 文件的方法；原 matchesLiveReturnWindow、receipt、sourceCurrent && freshTarget 完全相同的保护仍必查；:360、820–831 保持调用次数/guard 断言。tools/architecture/verify_boundaries.py:2228–2230 保持招呼完成返回检查；只修正调用定位为 pageNavigation，不放宽具体 current()/mayWrite()/idleSource()/freshListWindow()/completionBackCommandId。tools/architecture/test_gesture_safety.py:118–146,252–263,519–521 原 handleMomoPopup、inspectBoundSafetyClose、精确窗口与命令绑定断言保持；不因移动公共检查方法修改安全条件。tools/architecture/test_responsibility_ownership.py:1296 原 service 禁止 MomoNavigationController.Config 保持。其他路径合同、导出与类型引用的全量核对归 R2-07，不能由 Codex 自行决定是否保留检测。
- .github/workflows/export-pp-source-txt.yml:74 更新精确类名/新文件，不删除历史文本证据。新增目录不改 Gradle 模块。旧同名文件/声明/成员必须在切线批次同步退役，非业务下线，不删除其他文件、测试、历史数据。

## 8. 施工顺序与验收边界（设计，非授权）

NAV-01（公共 controller 与专属 matcher、装配及当前返回调用方）→ NAV-02（稳定样本及 gate）→ NAV-03（共享结构取证及招呼专属诊断）→ POP-01（公共扫描/卡片事实/预算）→ POP-02（共享物理证据/关闭决策/端口接线）。POP-01 依赖 NAV-01 的同一 clickableAncestor；POP-02 依赖 POP-01。每个批次必须先形成准确 consumer/import 清单，再迁移、接线、旧实现退役、编译/验证一起进行；不得为了先过编译保留平行旧实现。实际批次可按 R2-08 的依赖图合并但不能切断任何消费者。

导航验收：8种来源当前组件唯一且准确定位，窗口/代次/源变更、重复候选、无专属 matcher、未派发、晚回调、未知事实均保持原语义；确认源不等于确认目的地；原浏览/私聊/招呼/附近所有回路通过。弹窗验收：正常无弹窗继续、已知 deck 只压制精确结构弱候选、真实 Dialog/未知 dismissable/critical/预算不完整/其他窗/旧命令必须保留阻断；关闭只在已验证绑定路径，NOT_DISPATCHED 退款、UNKNOWN 不重放、完成后重扫；AI 资料页无安全关闭控件继续只读。HTA-B-10/B-11/B-18/B-29 的真机和指纹缺口并未由本次文档核销。

源码结论来自固定 SHA 的上述生产源、测试与架构检测实际读取。已完成本阶段明确符号、目标路径、依赖注入、状态、退役及验证设计；全仓无引用证明/仓外调用者/编译/设备尚未验证。R2-07 必须追加实际完整工程引用清单（不是再次裁决本文件已明确架构）；R2-08 才给 Codex 冻结任务。不得声称已经完成代码治理或最终可退役性证明。
