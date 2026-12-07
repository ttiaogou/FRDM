# HTA 当前施工检查点

- 仓库：ttiaogou/FRDM；唯一授权分支：PP-DEV。
- 原审计固定 SHA：30616947bb73f702b29b846e86dbda107c700cdb；tree 7765fc51e1d5d2be859b1ac825a390ac4974929b。
- 本次资料入库前远端 HEAD：4fc25565279c3c00c385bcfc257983b956770541。仅新增专项施工文档，不改变生产代码、测试或正式规范。
- 00、02、04、ARCHITECTURE 已在远端更新；执行以实际 HEAD 的 AGENTS.md 和现行规范为准，evidence/spec-snapshots 仅供历史追溯，禁止恢复旧规则。ARCHITECTURE 中的目标边界仍待实施验证。
- 用户已说明原 Codex 工作区的16个未提交文件为已通过授权接口续作的 STG 遗留，不再合并；Codex 报告已备份并同步远端。重新开工仍检查工作区和实际 HEAD；不覆盖他人改动。
- HTA-A COMPLETE；Chat 的 HTA-B 八轮全仓审计已完成。历史固定清单仍记载 249 个 FULL_TEXT 调用链待核、213 个 PARTIAL 未读范围待补、1 项完整核销；这些是历史未完成记录，不在本次标记为 REVIEWED/CLOSED。
- **当前施工准入：P1 已由用户授权直接开始。** 独立 P0/B9 补审阶段和全仓退出门槛已结束；原审计证据、索引、覆盖表、51项记录及已取得的补充核查全部保留。余项核验下沉至对应 P1—P6 施工条目，须在相关代码修改/退役前定向完成。不得继续纯审计检查点提交或以审计未完成阻挡无依赖施工。
- 继承远端 STG 已实际完成事项，按最新源码、测试、任务书与治理记录核对，不重复施工；原审计报告记录的是历史事实，不是新 HEAD 已验证事实。
- 当前施工树：分支 `PP-DEV`，HEAD `0841270cfe5624acb103ce6e6b63125eb926a916`，工作区仅待更新本检查点。GitHub CI `47681077995` 对当前HEAD完整PASS；远端跟踪引用下批提交前重新核验。

## P1 当前代码批次（IN_PROGRESS；基线 `4519493089c7473dd07f1dc41837146cfe670046`）

- 已从 P1 直接开始；本批落点为 B-04、B-06、B-07、B-17。2026-12-06 的具体改动：
  - B-04：移除“仅因 page-selected startup / unfinished historical session 即可从任意详情补领私聊主租约”的准入来源。现有主租约与有效持久恢复交接仍可接纳；启动标记和未完成记录本身不构成父事务授权。对应保护测试由 `r04aSelectedPrivateStartupAdmitsDetailLeaseOnlyAfterTwoFreshSamples` 迁移为 `r04aSelectedPrivateStartupCannotClaimAnUnownedDetailPage`，保留无未授权读取、无发送/手势、停止撤租等同用例断言。
  - B-06：只在 AccountBrowse 当前动态详情结构身份确认、命令绑定检查入口及完整弹窗/独立窗口安全检查通过时，允许将无 Activity 的子窗口标记为本次事务子窗；普通观察、主列表、未知/错包/遮挡仍不能取得该标记。`TargetAppReadinessSnapshot.isReadyForWindow` 继续要求精确 Activity/window/generation，不授予可复用写权。
  - B-07：`NearbyBrowseModeRuntimeAdapter.ownsChild/ownsRecoveryWindow` 不再把用户触摸并入路由归属判断；`canWrite`、queued action fresh-window check、触摸中断及后续动作门禁保持原样。
  - B-17：Android 连续手势每个空间移动段前重新执行原 `canDispatch`；撤权时仍按原零距离1ms `releaseContinuedPointer` 收起既有指针，再拒绝新增空间段。未改路径几何、采样、时间参数或平台派发入口。
- 首批检查点曾记 Gradle 待CI；该状态现由后续实际复测覆盖，详见本地续作批次。
- 本批旧代码状态：B-04 已移除两个“无父租约即可成为 eligible”授权来源（`pageSelectedPrivateStartupVerificationPending`、`historicalManualDetail`；其余恢复/历史状态用于原上下文保持仍保留），B-07 已退役归属判断中的两个触摸否决；B-17 旧的仅首段检查分支已被每空间段同等/更强检查替换。没有删除整文件、接口、默认配置或手势算法。
- 首批代码在本地 `9f4954b7`；其CI失败由后续本地根因修复覆盖，远端新CI仍待提交后验证。
- 未核销/待后续：B-08 无参启动旧链、B-16 旧重载及fixture迁移、B-22/B-26/B-32其他恢复职责与调用边界；B-11 X02 保持既有授权冲突登记；设备验证NOT_RUN。全局249 FULL_TEXT/213 PARTIAL 仍为历史待核记录，不计入已审。

## P1 本地续作批次（B-04/B-15 根因修复；待原子提交）

- 基线 HEAD `9f4954b7aca548ae4eb91923b104f25004329b1b`；分支 `PP-DEV`。本地工作区只含本批及相应测试/检查点变更，未触及其它分支。
- B-04：仅父事务仍持有私聊租约或持久恢复交接有效时接纳子页。移除启动未完成状态对详情页的误判，并保留真正冷启动无租约页只读拒绝。现有父租约不再额外依赖列表初始化状态；子页问题不反向撤销主事务。负例仍验证无租约、不读、不发送、不手势；授权详情夹具通过运行时 `claimTaskOwnership` 建立父租约。
- B-15：删除 `ModeRuntimePort.onAccessibilityServiceConnected`、AI/Account/Nearby adapter对应重连hook，以及AI两个旧重连包装方法。实际恢复继续由 `RunSessionCoordinator → onRunStarted → AiReplyModeRuntimeAdapter.preparePageSelectedStartup(taskId,resumeInterruptedRun)` 统一接管；招呼页面先重载适配器持久视图，再读取检查点并按既有双快照/恢复事务验证。断开持久化、run generation、STOP、回执与租约边界保留。AccountBrowse 仍在运行启动路径恢复工作流。`AiReplyObservationRuntime.scheduleInitialObservation()`无参入口仍仅有测试fixture引用，属于B-08待裁决旧链，本批未标记退役。
- 根因修复：CI `47669996805` 测试组失败报告不可下载（GitHub返回Forbidden）；本地重现并修复详情测试夹具未由运行时租约控制器建立父租约的问题；同时将招呼持久重载放在统一已选任务启动中，确保检查点读取先于恢复判断。原安全断言与真实冷启动负例均保留。
- 实测：`gradle :core:test --rerun :business:test --rerun` SUCCESS（业务报告 1,073 tests、0 failures；Core成功）。`python3 -m unittest discover -s tools/architecture -p 'test_*.py'` PASS（311 tests）。`python3 tools/architecture/verify_boundaries.py --root . --show-advisories` PASS（18条既有advisory）。`git diff --check` PASS。`:app:testDebugUnitTest` 被隔离 Android SDK 缺少 `build-tools;34.0.0` / `platforms;android-35` 且许可证未接受阻断；不计通过。真机NOT_RUN。
- 变更统计（含测试与治理，不含生成物）：14个现有文件，+87/-158行。净减对应旧接口、3个adapter override、AI connected hook/无效log注入及两个runtime重连转发实际删除；对应行为迁入唯一页面启动入口，相关安全用例仍在。6个生产Kotlin文件合计814,869→808,429字节（-6,440）；未新增生产文件。
- 旧符号处置：ModeRuntime连接hook与3个adapter override REMOVED；AI adapter `onLog` 参数/CompositionRoot注入 REMOVED；两个 `reload*CheckpointAfterServiceReconnect` runtime包装方法 REMOVED，必要检查点加载仍由统一页面启动事务执行。无参 `scheduleInitialObservation()` KEEP/PENDING B-08（生产引用已无，测试fixture仍引用）。
- 远端/CI：上述差异未提交；Android应用测试因隔离SDK许可证未接受未执行。下一步完成全差异复核、提交至PP-DEV、确认远端CI，再继续P1剩余项。

## P1 B-08 选定任务启动入口与探测修复（COMMITTED; CI business evidence gate pending correction）

- 基线 HEAD `f58f7e75b350745c7be13fac488281ca38caacfb`，分支 `PP-DEV`。本批涉及5个生产/测试/结构检测文件，另更新本计划与检查点两份治理文件。
- 旧链退役：移除 `AiReplyObservationRuntime.scheduleInitialObservation()` 无参入口及其 nullable 私有重载；移除 `pageSelectedStartup` 构造开关、旧 `pageSelectedStartup=false` claim/`ensureMessageWorkArea` 分支及未选任务检查点加载。`AppCompositionRoot` 不再传旧开关。生产启动统一经 `preparePageSelectedStartup` 进入非空 `startSelectedTaskObservation(selectedTaskId, resumeInterruptedRun)`。AI范围内旧符号反查无命中；AccountBrowse同名开关属独立任务，保留。
- 根因及修复：选定的收到招呼/页面启动分支此前只记录等待首个新鲜页面路由，却没有安排只读页面探测；无参旧启动路径曾掩盖此遗漏。选定入口现在在等待期间安排 `scheduleFullInspection()`，探测不获取租约、不产生写动作。私聊恢复检查点未准入时也安排被动探测，保持 no-run/no-lease/no-action。
- 测试迁移：既有运行时用例改由明确的page-selected fixture启动；测试已通过父级准入的下游行为时，fixture显式建立父租约并标记初始化完成。冷启动拒绝、恢复、稳定采样、页面身份、窗口和动作安全断言保留。`PrivateMessagesGoldenClosureTest`迁移至已接线入口。架构源码断言同步更新入口名，并继续要求archive admission为业务启动门槛。
- 本地验证：`:core:test --rerun :business:test --rerun` PASS（Core通过；Business 1,073 tests通过，0 failures/errors）；`python3 -m unittest discover -s tools/architecture -p 'test_*.py'` PASS（311 tests）；`python3 tools/architecture/verify_boundaries.py --root . --show-advisories` PASS（18条既有advisory）；`git diff --check` PASS。应用单测/APK和设备结果以本批CI为准。
- 当前暂存前全差异：7文件，+223/-213行（其中5个生产/测试/架构检测文件以及2个治理文件）；两处生产Kotlin文件合计782,360→780,179字节（-2,181），未新增生产文件。统计以本次Git diff与当前tree为准。
- 已原子提交并推送：`5e2743ae3c89395b612f1419e4a50e35bb33ca5c`。GitHub CI `47679336249` 的架构/动作安全/资源、Core/Gesture、两APK构建及适用签名均通过；Group 3 `verify_business_results.py` 失败。CI job日志和报告附件均返回403。其后确认B-04业务证据清单仍引用已被授权新契约替代的旧正例，以下一节记录映射纠正。CodeQL及发布任务条件性SKIPPED，设备验证NOT_RUN。
- 下一步：完成B-04证据映射纠正并等待新SHA完整CI通过，随后继续P1剩余条目。全仓待核记录与设备验收不在本批核销。

## P1 B-04 业务证据清单 CI 对齐修复（COMPLETED; CI_PASS）

- B-08提交 `5e2743ae3c89395b612f1419e4a50e35bb33ca5c` 的 GitHub CI `47679336249`：架构/动作安全/资源门禁PASS，Core/Gesture门禁PASS；六模块Gradle测试命令PASS，OCR与Freedom APK构建及适用签名检查PASS；业务证据汇总门禁FAIL。CodeQL及发布任务按workflow条件SKIPPED。
- job日志和Gradle报告附件下载均由GitHub结果存储端返回403，无法获得完整错误清单。当前证据清单仍要求旧B-04正例 `r04aSelectedPrivateStartupAdmitsDetailLeaseOnlyAfterTwoFreshSamples`，而授权后的冷启动安全契约由 `r04aSelectedPrivateStartupCannotClaimAnUnownedDetailPage` 替代。新测试显式验证无父租约时不取得租约、不读消息、不尝试进入工作区、不发送手势，并保留就绪负例与停止撤租断言。唯一旧方法映射已迁至该新负例，未删除测试或弱化准入。
- 本地完整六任务命令被隔离SDK中缺少已接受许可的 `build-tools;34.0.0` 与 `platforms;android-35` 阻断，未能复现远端完整报告；Core/Business与架构门禁已独立PASS。此修复仍待提交后完整CI确认，不核销CI失败。
- 修复提交 `e787e29a94cf597d042598b145628ff8cd574de4` 的 Freedom CI `47680102688` 完整PASS：架构/动作安全/资源、六模块测试与手势/业务结果门禁、Freedom/OCR APK及适用签名检查成功；CodeQL、发布任务按条件SKIPPED。该提交CI确认上述映射迁移有效，随后自动继续P1。

## P1/P4 B-16 唯一受控手势派发SPI（COMMITTED; CI_PASS; DEVICE_NOT_RUN）

- 基线HEAD `e787e29a94cf597d042598b145628ff8cd574de4`，分支`PP-DEV`。前置B-08/B-04完整CI `47680102688` PASS。
- 旧链退役：删除 `GestureExecutionPort` 2/3/4参数默认降级和“`ACCEPTED`即调用`onPlatformDispatch`”推断。保留唯一5参数抽象派发合同（spec、listener、commandId、canDispatch、onPlatformDispatch）；Android Gateway 与 AndroidGestureDispatcher 仅实现/转发此完整合同。所有运行时测试dispatcher fixtures均迁移到五参数并明确守住guard及真实派发回执边界。生产/测试反查未见旧重载实现。
- 安全合同：队列接纳不被当作实际派发；command ID不再经默认重载丢失；平台调用仍由 `AndroidGestureDispatcher` 唯一持有。未修改路径/分段/轨迹、时间、坐标及 `releaseContinuedPointer` 物理释放算法。新增架构硬检测更新为Gateway单一受控dispatcher调用，安全模块边界保持。
- 验证：`:gesture-core:test --rerun :gesture-runtime:test --rerun` PASS；`python3 -m unittest discover -s tools/architecture -p 'test_*.py'` PASS（311）；`python3 tools/architecture/verify_boundaries.py --root . --show-advisories` PASS（18条advisory）；`git diff --check` PASS。提交 `0841270cfe5624acb103ce6e6b63125eb926a916` 的 Freedom CI `47681077995` 完整PASS：架构/动作安全/资源、六模块测试与手势/业务门禁、Freedom/OCR APK与适用签名均通过；CodeQL/发布按条件SKIPPED。`gesture-android`没有JUnit source set，真实系统分段、拒绝后释放与物理回执仍需设备验收，当前NOT_RUN。
- 实际提交差异：8文件，+74/-76行；含3个生产Kotlin文件、1个runtime测试、2个架构检测/结构测试和2个治理记录文件。生产Kotlin合计77,433→74,993字节（-2,440），未新增生产文件。旧代码退役清单：`GestureExecutionPort` 2/3/4参数入口及3/4参数默认转发REMOVED；Gateway/Android dispatcher各3个兼容重载REMOVED；唯一5参数入口与平台dispatcher保留。无手势算法、release逻辑或生产安全门禁删除。
- 下一步：继续P1剩余B-14/B-22/B-26/B-32等适用项；本批设备验收不核销。

## P2 B-47 共享文本归一化（COMMITTED; CI_PASS；基线 `3a924abb2599decc64787a334d1d7ade1ec61b97`）

- 已定向核验 B-47 生产调用：`MomoChatMessageReader.kt:811` 对 `MomoChatUiTextFilter` 精确标签匹配和 `MomoChatMessageTextEvidencePolicy` 宽泛证据匹配使用 OR；formal body 安全分支在 `MomoChatMessageTextEvidencePolicy.kt:190`。二者有意保留不同匹配语义，不把 Reader 双路或 contains 升格为正文通用过滤。
- 本批修改：两处原各自构造相同归一化正则，现共用 `MomoChatUiTextFilter.normalizeUiText`；重复词表由正文证据策略引用权威公共词表。精确 Filter 的额外“通过敲敲向你打招呼”保留为独立精确词项，不污染宽泛词表。测试新增归一化一致性、exact/broad差异、敲敲标签差异及 formal body“发送/图片”正文保护。
- 旧代码处置：重复正则与重复 common词表 `REMOVED`；两种匹配模式、Reader双消费和正式正文保护 `KEEP`（分别承担 UI 精确标签清理与宽泛结构噪声分类）。无需新增生产文件；Reader 第811行未改。
- 本地验证：`python3 -m unittest discover -s tools/architecture -p 'test_*.py'` PASS（311）；`python3 tools/architecture/verify_boundaries.py --root . --show-advisories` PASS。`git diff --check` PASS。Kotlin定向测试及 Gradle app tests 未运行：仓库无 `gradlew`，环境未安装 `gradle` 且 `ANDROID_HOME/ANDROID_SDK_ROOT` 未配置。单独运行 `verify_business_results.py` 因不存在本地Gradle结果XML而按门禁设计报告未执行 suites；这不是测试通过证据。提交后的CI负责完整六模块测试及APK构建。
- 变更统计（代码部分、提交前）：2个生产Kotlin文件与1个既有测试文件，+34/-12行；未新增/删除文件。生产变更仅在 Momo adapter 内共享一个归一化实现和 common词集，没有跨模块职责变化。
- 已提交并正常推送：`0242338530083ce9cffdac0f32b1d6db569fff05`；远端分支回读一致。Freedom CI `47682524852` 完整SUCCESS：Group 1 architecture/action safety/resources、六模块Gradle tests与Gesture/Business结果门禁、Freedom/OCR APK及适用签名检查均PASS；CodeQL及发布按workflow条件SKIPPED。此CI不代表设备验收。
- 下一步：提交并验证 P1 A-03 的当前代码修复；之后继续P2剩余B-01/02/03/05/09/13/21/23/25/29及其必要闭环。

## P1 A-03 页面归属与动作就绪解耦（COMMITTED; CI_PASS；基线 `0242338530083ce9cffdac0f32b1d6db569fff05`）

- 根因复核：`MomoSocialAdapter.inspectUnifiedEntryPage` 对 ACCOUNT_BROWSE 未分类子页把 `inspectObservedBrowseCommentReadiness(...).ready` / `inspectGesturePageReadiness(...).ready` 作为 `ownedNestedPage`，再交给 `RunSessionCoordinator.reconcileUnclassifiedPage`。暂态遮挡/不完整动作安全检查因此会否定当前父任务归属。改为仅按当前任务仍是 ACCOUNT_BROWSE、没有识别到冲突顶层业务入口、且当前 live 页面不是私聊详情来保留 route ownership/read-only hold；`inspectUnifiedEntryPage` 仍只从目标包活动窗口取证，其他主入口识别/切换路径不变。
- 动作安全保留：此结论只维护父路由生命周期，不生成 UI 写 token。`AndroidAccessibilityGateway.evaluateCurrentReadiness` 的当前包/Activity/窗口/页面/弹层检查、TaskCoordinator租约、`UiWriteAuthorization`、命令目标与最终派发新鲜复核均未改。A-02 的 AccountBrowse详情无Activity通路仍仅能由已绑定命令、当前完整详情结构身份与同一窗口确认给出 `transactionChildWindowConfirmed`；普通观察/过期窗口仍拒绝写入。
- 定向保留项：B-14 Service窗口转换须保持代次失效/旧坐标及手势清理顺序；B-22 chat list 稳定化要求同Activity、同window generation和当次tab/list/viewport锚点，负例保护存在；B-26 greetings fingerprint 唯一生产者 `MomoSocialAdapter.receivedGreetingsListWindowIdentity` 需当前目标包、有效精确窗口和收到招呼列表结构指纹，Registry再按 `allowedTaskIds` 限定，跨模式/无指纹负例已有 `UnifiedRecoveryRouteRegistrationTest`；B-32 `RecoveryContext.observeTarget` 用于跨route/run/checkpoint恢复目标双样本，和页面局部稳定采样不是同一权威事实，现有 `BusinessRecoveryProtectionTest` 覆盖不同route、变更fingerprint、失效与verified checkpoint交接。上述均KEEP/REUSE，不作无证据删除。
- 新增保护测试位于 `MomoPageObservationProtectionTest.AccountBrowseNestedPageOwnershipTest`，验证同父任务下的UNKNOWN/NON_CHAT且无顶层冲突保持归属；已识别顶层、私聊详情、其他任务或缺少页面事实均不保持。其与 `RunSessionLifecycleProtectionTest.unknownEntryRevokesWriteTokenButRetainsRuntimeAndRequiresFreshOwnedPageProof` 共同覆盖只读 hold/重新授权路径。
- 此批本地验证：架构 unittest 311 PASS；`verify_boundaries.py` PASS；`git diff --check` PASS。代码提交 `471361d38d9ea4bf0cc628e22a69f776b6ea6a14` 的 Freedom CI `47683316450` 完整SUCCESS：架构/动作安全/资源，六模块测试/手势与业务证据，Freedom/OCR APK与适用签名检查均PASS；CodeQL条件跳过。设备未验证。
- 本批代码实际差异为2个既有文件，+41/-4行（含测试+24）；没有新增/删除文件。代码提交 SHA 及完整CI见上。

## P2 B-01 普通私聊详情历史搜索与恢复门禁分离（COMPLETED; CI_PASS；基线 `471361d38d9ea4bf0cc628e22a69f776b6ea6a14`）

- 当前调用区分：保留 `AndroidRecoveryExecutionGate` 的真正 checkpoint/跨route恢复、身份/返回确认、读取延期、不可读视觉返回等调用；仅普通已持有私聊任务的历史搜索 `privateDetailSearchReady` 去掉重复的通用 Android recovery READY 判定。业务侧仍要求当前私聊任务/租约、已选未读候选或已恢复绑定、session/window键、无身份返回/发送/草稿挂起、fresh structure、消息列表安全视口与窗口证据。
- 对应旧阻断等效迁移至最终执行安全层：唯一 `private-detail-search-` command 在 Momo UI 安全完整、实时包/window、绑定的 `CHAT_DETAIL_CANDIDATE` 都确认后，且仅当 Activity 字段为空时，设置 `transactionChildWindowConfirmed`。Gateway 与原 GestureExecutionCoordinator 仍检查 UI授权、当前run/命令目标、窗口代次、弹层和实际派发；真实恢复 gate 保持 fail closed。`isReadyForWindow` 不转换为可复用写许可。
- 测试/硬检测迁移：新增 `PrivateDetailSearchReadinessContractTest` 覆盖 exact命令前缀、空Activity、详情页、命令/页面类型负例；保留 `AndroidRecoveryExecutionGateTest.nodeFreeGreetingsPageStillRequiresTrustedActivityAndLiveAndroidReady` 等恢复负例。`test_lifecycle_recovery.py` 已从“普通搜索必须调用恢复gate”迁移为要求精确command、空Activity、实时CHAT_DETAIL及保留恢复gate的检测。
- 本地验证：B-01相关 architecture tests 3 PASS；全套 architecture 311 PASS；`verify_boundaries.py` PASS；`git diff --check` PASS。GitHub Freedom CI `47684288560` 完整 SUCCESS：架构/动作安全/资源，六模块 Gradle 测试及手势/业务结果门禁、Freedom/OCR APK及适用签名检查均通过；CodeQL、发布按条件SKIPPED。设备未验证。
- 旧代码处置/范围：普通搜索重复业务恢复READY阻断 `REMOVED`；原恢复授权、发送身份、页面指纹、窗口/触摸/overlay与最终dispatch门禁 `KEEP`。当前变更5个既有文件，暂无新文件。
- 已提交并正常推送：`e9be3647ee014174455b93694003510d02630798`；远端 `PP-DEV` 回读一致。下一步按计划继续 P2 B-02/B-03。

## P2 B-02/B-03 定向核验进度（IN_PROGRESS；未核销）

- B-02 当前边界已对照实际生产调用：`MomoChatPageInspector` 仅以完整可见标题、composer、表情控件指纹分类 `CHAT_DETAIL_CANDIDATE`，页面分类早停也依赖三者齐全；`MomoChatMessageReader.readRecentMessages` 又要求 detail 分类、有效标题及精确 canonical message-list target。普通搜索层虽复用该reader的局部消息列表扫描，但不能在这些基础不成立时取得可读消息批次。`collectChatWindowEvidence/windowSessionKey` 同时要求 message+input 同窗及标题；这些严格证据也被绑定、历史、OCR与发送路径使用。
- B-02 本批尚未修改生产代码或声称通过：目前证据不足以仅在 runtime 放宽 `windowSessionKey` 并满足“composer/title/avatar 暂缺仍可读”的验收，因为底层统一reader和页面分类依赖仍会先拒绝。继续检查当前可复用的同窗已授权访问/详情结构证据及受影响负例；若计划范围内找不到可保持未知页/不完整扫描隔离的已授权结构入口，记录为该子项的安全证据阻塞，其他独立项目继续。
- B-03 定向调用分类完成：`inspectGreetingChatAdmission(requireDetailReady=true)`只用于新绑定，需task/row/verified ID/display header/message+input exact same-window title及current lease，必须KEEP；`greetingBindingRejectReason`当前把这份full admission重复执行于已绑定会话的结构读取、OCR/发送回执和父路由归属。后续拟拆为：父归属/结构读取检查已有binding对象身份、visit/run、task lease、当前消息列表窗口代次及安全扫描；新绑定与所有发送、OCR终态、完成/返回仍调用完整binding比较，不减ID、行、会话目标或回执合同。原目标同窗口短暂缺少标题时只允许已有binding的只读准备，标题变化/错ID、换窗/代次、跨run/visit及未确认发送仍必须拒绝对应业务动作。该实施路线仍需新增对照回归并核验所有调用后才算通过。
- 当前下一项施工必须先复用已有访问/绑定事实完成B-02局部搜索拆分；不得因B-02的底层完整页面指纹/Reader契约证据不足，伪造已通过或放宽未知页安全分类。其他不依赖该基础的B-03目标引用核查可继续。

## P2 B-02/B-05 搜索证据与唯一指纹投影（COMPLETED; CI_PASS）

- 本批基线为 `e6813ca8bfbf2e7263842834bf491b2296b7ff4d`，分支 `PP-DEV`。定向复核沿用 STG-F 已核实的四种详情结构：标题+composer、toolbar avatar+canonical message list、canonical message list+editor gallery、layout editor位于gallery且有bottom container并具composer或emotes。现由同一个 `MomoChatDetailFingerprintPolicy` 为信号分类和inspection属性提供单一判定；页面身份不提供联系人身份或发送授权。
- 根因修复：详情识别此前只承认标题/composer/emotes组合，导致经已授权私聊事务选中的会话在composer暂缺时被当作未知页。Inspector现在采集四条结构路径的精确ID、节点类型、可见性/有效bounds及必要祖先关系；仅在完整扫描且命中一个获准结构组合时提前结束。peer message avatar不能替代toolbar avatar，扫描不完整仍为UNKNOWN。
- 搜索证据：普通选中未读搜索新增只读 `searchChatWindowEvidence`，由canonical message-list的真实窗口、包名与会话标题形成批次键；fresh page、结果批次、候选任务及窗口代次持续复核。不依赖composer，因此支持composer缺失下的搜索。标题仍须匹配，故标题缺失时拒绝消费消息；此为错会话隔离保护，不报告为已实现的标题缺失搜索。旧 `collectChatWindowEvidence/windowSessionKey`、身份采集与OCR/发送完整绑定未放宽，BACK与未知页门禁未改。
- B-05重复指纹布尔表达已迁移至唯一策略（两处属性共用同一函数），两种结果保持一致。只为调度归属删除了额外的title非空判断；已绑定联系人身份/私聊跟进、发送、安全回执及返回仍保留各自严格标题比较。
- 保护测试覆盖四种指纹正例、遮挡/不完整扫描负例、peer-avatar冒充负例；golden closure覆盖无composer可搜索、标题错误/窗口代次变化/批次键不匹配拒绝，并保留完整窗口证据所需composer的负例。更新结构检测以要求搜索路径使用搜索专用证据，不代替运行时安全检测。
- 实际改动9个既有源码/测试/结构检测文件，另更新本检查点；无新文件。差异 +211/-30 行。6个生产Kotlin文件合计 1,316,856→1,323,404 字节（+6,548）；净增为新增四路精确结构证据与搜索专用窗口证据，旧双重指纹判定已由唯一策略取代；发送/身份严格证据KEEP。B-03调用拆分尚未实施。
- 首次提交 `588a8464afe07e06bf6d4db10fb53630241012e7` 的CI `47686660519`：架构/动作安全/资源门禁PASS，OCR/Freedom debug APK与适用签名PASS；完整Gradle任务FAIL，报告现已可下载。精确失败为 `AiReplyObservationRuntimeTest.r04dCancelledListScrollCanAdmitVerifiedDetailWithoutCompletingListRecovery` 与 `PrivateMessagesGoldenClosureTest.m01e2RecoveredCardOnlyDetailSearchesBeforeIdentityAndNeverAdmitsBusiness`。两者均因等待已授权 observed-detail 恢复/只读搜索条件未达到而超时。
- 根因：本批将 `currentSessionHeaderMatchMode(snapshot)` 放在 `privateDetailSearchReady` 的通用入口，误要求已绑定观察详情具备 currentSessionName。该恢复路由以保留的 source snapshot 及 `binding.matches(snapshot, windowSessionKey(snapshot))` 核验准确原标题、窗口和代次；当前 session name 在“已读列表触发的观察恢复”中可以为空。此处额外检查挡住该既有合法恢复通路。
- 根因修复提交 `d4f8cdaa05e3de8d7ba8b65c7403652641b99c3a` 已快进至远端 `PP-DEV`（父提交核验、`force:false` 更新及变更文件blob回读一致）。CI `47689789691` 完整SUCCESS：架构/动作安全/资源、六模块Gradle测试及手势/业务证据门禁、Freedom与OCR debug APK和适用签名检查均通过；CodeQL、发布按条件SKIPPED。修复中保留两个原失败用例。
- 网络恢复后验证：`github.com` HTTP 200、`git fetch origin PP-DEV` 成功，`gh auth status`确认GitHub登录可用。此前常规Git连接被代理拒绝的问题已解除。设备仍NOT_RUN。
- 标题缺失搜索仍因会话隔离而拒绝消费消息，不核销为支持；下一批为P2 B-03/B-09合并的收到招呼业务闭环，之后继续P2剩余项及P3—P6。

## P2 B-03/B-09 收到招呼绑定读取职责合并批次（COMMITTED; CI_PASS）

- 基线：本地/远端PP-DEV `d4f8cdaa05e3de8d7ba8b65c7403652641b99c3a`；工作区此前干净。批次只涉及收到招呼已绑定详情的访问/读取准备、其共享证据调用及相应测试/结构检测。
- B-03：新增运行时局部只读准备判定，要求同一个已存在binding对象、同一visit/run generation、收到招呼父任务当前租约、详情目标包、准确消息列表windowId/generation及完整安全扫描；临时缺失标题可保留同窗结构读取准备，显式冲突标题、错窗口/代次、行/visit变更、旧租约、恢复中及不完整/离屏扫描拒绝。已绑定访问不会仅因严格身份证据暂时缺失而重建/替换binding。
- OCR终态、模型/草稿、联系人身份、发送、样本持久化、完成与安全返回仍使用原 `greetingBindingRejectReason` 完整比较；标题缺失时消息读取器与严格结果门禁均不允许进入OCR或业务计数。现有错ID、换行、跨代、租约失效、未确认发送、双样本和返回保护未迁移或删除。
- B-09：运行时与测试改用 `AiReplyPageEvidence.kt` 唯一实现的 `chatHeaderMatchMode/collectChatWindowEvidence/verifyChatWindowEvidence`；实际移除 `ReceivedGreetingsChatEvidence.kt` 的三个转发方法。反向引用扫描对旧符号零命中。该文件仅保留仍有运行时多处生产消费者的 `hasOffscreenGreetingChatLocators`，不删除整文件。共享证据正负测试直接验证唯一实现。
- 本地验证：`AiReplyObservationRuntimeTest`（230）、`ReceivedGreetingsGoldenClosureTest`（9）、`PrivateMessagesGoldenClosureTest`（48）共287 tests PASS；新增临时标题缺失用例证明只允许同一binding及同一消息窗口的结构准备，未触发OCR/草稿/样本/完成；现存late-OCR错行、ID、标题、窗口、租约及run generation拒绝用例保留且通过。架构unittest 311 PASS，`verify_boundaries.py` PASS（18条既有advisory），`git diff --check` PASS。APK与完整远端CI验证见提交记录；设备NOT_RUN。
- 差异：5个代码/测试/架构文件，+113/-35行，无新增文件；生产Kotlin文件 `AiReplyObservationRuntime.kt` +3,211 bytes、`ReceivedGreetingsChatEvidence.kt` -710 bytes，合计净增2,501 bytes，用于职责分离；3个只转发方法物理删除，offscreen locator保护保留。另有2个已授权治理检查点文件更新，均与该批一并提交。
- 原子提交并正常推送：`56388ce4831255219bbf5f63f41d0f0ca9f6db2a`。提交后本地HEAD、远端 `PP-DEV` 与七个目标文件回读一致，工作区干净。GitHub CI `47691934458` 完整SUCCESS：架构/动作安全/资源、六模块测试与手势/业务证据门禁、Freedom与OCR debug APK及适用签名均通过；CodeQL与发布按条件SKIPPED。设备NOT_RUN。

## P2 私聊身份/发送与招呼卡片完整职责批次（COMMITTED; CI_PASS）

- 基线：`56388ce4831255219bbf5f63f41d0f0ca9f6db2a`，分支 `PP-DEV`；开始时工作区只含本批实施中差异，远端快进状态已核对。批次按私聊身份观察、消息/OCR/发送回执合同和招呼卡片入口调用链合并，覆盖 B-13/B-21/B-23/B-25；B-29 的页面指纹主体保持到 P4 按既有保护裁决处置。
- B-13：适配器不再重复裁决卡片页Activity、树截断及双样本window/windowId；`MomoSayHiCardListTapPolicy.evaluate` 是结构/Activity/标签唯一owner。适配器仍检查window current；双样本目标路径/位置/矩形、扫描完整性、快照年龄、gesture context和提交前事务检查保留。架构测试新增单owner/保护项断言；既有错Activity、截断、缺失/重复标签、移动目标、换window及过期目标测试保留。
- B-21：`ObservedPrivateChatIdentityTarget.sourceWindow` 可从完整同窗消息列表读取来源，不再要求输入框必有；仍按 `windowIdentityKey()` 对照消息窗、包/windowId/generation、detail身份、conversation、run/visit和完整树。缺输入框正例及已提供但错窗的输入目标负例新增；身份源不创建草稿/发送绑定。
- B-23：`ChatMessagePort` 的结构读回退、丢请求有效性predicate的异步重载、丢 `confirmedBaselineObservationId` 的发送确认重载已从接口删除并改为显式实现合同；Momo仅保留真实结构读、predicate-aware异步读及5参数发送proof。`ChatDraftSendPort` 两参数兼容口和默认丢terminal callback的三参数桥接物理删除；`MomoSocialAdapter`/`MomoDraftTransactionController` 两参数转发物理删除，测试fake迁到带终态callback入口。结构fixture现独立返回无OCR执行结果但保留OCR目标几何；延迟OCR在交付时再次检查请求有效性，发送confirmation fake保留有效性predicate与baseline ID。已核查无生产双参数sendDraft和旧send-proof重载引用。
- B-25：删去 `sendDraft` 中 `isCurrentDraftTarget` 后立即重复的同步包名/Activity判断；`isCurrentDraftTarget` 仍验证相同页面目标包、Activity、window和conversation title，根节点读取、异步执行/聚焦后复核及实际派发前安全复核均保留。
- 测试适配保留业务断言：OCR调试logger独立正向单测继续验证正文转义/方向/去重和空结果；新增未绑定私聊不得发起OCR/不得记录OCR正文的门禁测试。此前依赖结构读兼容桥的deferred fake迁为显式结构与OCR分阶段回调；错误窗口、超时、重复回调、迟到结果、发送UNKNOWN及终态回执断言均保留。
- 本地验证：`:business:test` 全量 1,074 tests PASS；`:app:testDebugUnitTest --tests MomoReceivedGreetingsProtectionTest --tests MomoIdentityProfileRecoveryTest` PASS（招呼卡片/身份保护）；`python3 -m unittest tools.architecture.test_entry_authorization` 41 tests PASS；`git diff --check` PASS。全量app/六模块CI及APK尚待本批提交后CI。设备NOT_RUN。
- 改动文件共13个（生产5、测试6、治理2），无新增/删除文件。生产Kotlin实际差异 `+16/-73` 行、净 `-57` 行，五文件总字节由588,776降至585,822（净 `-2,954` 字节）；整体提交 `+288/-188` 行。生产退役包含ChatMessagePort的4个兼容/丢失合同默认桥接实现及2个旧send-proof重载、ChatDraftSendPort两参数抽象入口和Momo的2个两参数转发；另外迁移52处旧测试fake签名。单owner集中保留目标检查、必要fresh-window/dispatch时复核及发送/身份保护，未以代码净删替代安全核验。
- 文件：`MomoDraftTransactionController.kt`、`MomoSocialAdapter.kt`、`RunDiagnosticsStabilityTest.kt`、`ChatDraftInputPort.kt`、`ChatMessagePort.kt`、`ChatSessionManagementPort.kt`、`AiReplyObservationRuntimeProtectionTest.kt`、`BusinessMessageSessionProtectionTest.kt`、`PrivateMessagesGoldenClosureTest.kt`、`AiReplyDecisionAndDraftProtectionTest.kt`、`CHECKPOINT.md`、`EXECUTION-PLAN.md`、`test_entry_authorization.py`。原子提交 `22127581c2bc62ce2771b1aa2c07545b8f094a42`，从 `56388ce4` 创建并正常推送；远端`PP-DEV`回读一致。完整CI `47695423885` SUCCESS：架构/动作安全、六模块测试及业务证据门禁、Freedom/OCR debug APK及适用签名通过；CodeQL与发布按条件SKIPPED。下一批继续P3；B-29保持未核销并进入P4。

## P3 共享资料页滑动许可收敛（COMMITTED; 源SHA CI失败，映射已在P4重验通过；B-10 有证据门槛；B-11 X02 阻塞）

- 本批基线：`22127581c2bc62ce2771b1aa2c07545b8f094a42`。定向复核实际实现确认私聊/收到招呼的身份事务通过同一个 `MomoInboxIdentityCaptureState.ProfileCapture.PersonalVisit` 包含现成 `PersonalDynamicVisit`；附近父任务直接使用同一个 `PersonalDynamicVisit`。本批不重建访问能力或改变附近未知动态数/不采ID规则。
- B-12 实际退役：删除 `MomoSayHiProfileScrollPolicy.permitsPendingProfileScroll`、`matchesProfileSurface` 与仅供它使用的五个 `PROFILE_SURFACE_IDS`；此前只有测试调用、生产无调用。资料滑动唯一许可仍是 `permitsIdentityProfileScroll`，核实其AI_REPLY模式、当前身份事务pending、有效且完全相同的活动/交易windowId，以及 `MomoGesturePageReadinessInspector` 的当前完整资料树、安全viewport、触摸/任务及派发前复核。旧测试已迁移为该唯一许可的通过/错window/无pending/负window/wrong-mode矩阵；B-12两处五锚点旧fixture均完成处置，反查旧符号零引用。
- B-10 分处置：现有 `PersonalDynamicVisit` 单实现和三个来源共享已证实，无需新增或迁移重复执行器。保留 `PersonalVisit.owns` (`MomoSocialAdapterComponents.kt:265–273`) 对同包/windowId、Activity、代次和阶段的条件，以及 `advanceAiPersonalVisit` 的多时点门禁。要放宽“generation前进但同windowId不同Activity仍属原访问”，当前缺少合法动态子页Activity变化时其导航ticket与窗口结构相符的正证据；已有 `personalDynamicVisitCommandsStayBoundToOriginalIdentityCaptureAndLease` 覆盖错lease/windowId/generation，但未覆盖合法/错误同窗Activity差异。移除会允许跨页误接，同样保持会在真实Activity变化时暂停访问。需Chat补充：合法Profile→Dynamic实树/同窗代次/ticket正例及同windowId非目标Activity负例，并裁决哪一项是原访问身份；在此之前B-10该Activity条件BLOCKED，其他shared-visit实现复用已保留。
- B-10 同方法内初次准入、reserve前和平台dispatch前的 `current()/mayWrite()` 是不同时间点重查任务lease、UI写授权、用户触摸、window与exact pending action；这不是同一快照的重复裁决，本批KEEP。实际采ID/返回及附近不采ID/数量未知跳过仍分别由原业务父事务和shared visit推进。
- B-11 延续 X02 BLOCKED：`submitVerifiedProfileBackNavigation` 在 `dialog.h` 存在时走系统BACK，与现行02/04规范冲突；现有证据只证明弹窗窗口存在与安全重验，没有该弹窗真实可点击关闭控件的精确节点/bounds/可派发结果。无此证据不得盲点、盲滑、拓宽BACK允许范围；需具体弹窗节点树及合法 `submitPageReturn` 关闭动作的真实派发/目的页证据，或由Chat按正式规范授权解决。该阻塞不影响B-12已完成或后续独立P4/P5。
- 本地验证：`:app:testDebugUnitTest --tests MomoReceivedGreetingsProtectionTest --tests MomoIdentityProfileRecoveryTest` PASS（44 tests）；`:business:test --tests BrowseGoldenClosureTest` PASS（36 tests）；旧permit符号全仓app/src反查零命中；`git diff --check`、41项architecture unittest和`verify_boundaries.py` PASS。设备NOT_RUN；本批远端CI待推送后跟踪。
- 当前差异：生产 `MomoSayHiProfileScrollPolicy.kt` 删除20行；`MomoReceivedGreetingsProtectionTest.kt` 迁移测试 `+12/-55` 行；两份代码文件合计 `+12/-75` 行、零新增/删除文件。实际提交 `a89f8eb00f6eea342d883f11ee3c58fe815ced4a`，从 `22127581` 创建并已推送；原SHA CI run `47696102622` 的架构检测、两APK构建成功，业务结果证据门因 `business_capability_evidence.json` 仍登记已退役测试名而失败。根因为B12测试改名后的治理映射未同步；修正随P4批次提交 `cb4e8fb81736765025dca1dcbe3a4168546de95d` 发布，run `47696845688` 已通过整个CI（含业务结果门与两APK构建）。

## P0/B9 增量核验（ENDED_AS_INDEPENDENT_STAGE，2026-12-06）

> 2026-12-06 用户后续指令将本节状态调整为 **ENDED_AS_INDEPENDENT_STAGE; AUDIT_ITEMS_RETAINED**。本节下方历史证据继续有效；未完成项不核销，仅供对应代码施工前定向使用。

- 开工复核：`origin` 为 `https://github.com/ttiaogou/FRDM.git`；本地/远端 `PP-DEV` 均为 `d81fe086b2905d9fa3077a86ff40ff077b5f0d7f`，tree `1ad280d2b0afa9e2dc5ab3cb09cf41fb918d2aa6`，工作区干净。该 SHA 相对固定 B 审计基线 `30616947bb73f702b29b846e86dbda107c700cdb` 的差异为 34 个施工/规范文档文件；未发现生产源码、测试、构建或 CI 文件变化，故这些固定基线源码结论可作为候选证据继续复用，仍须对当前调用链逐项核对。
- 当前正式规范：本 HEAD 的 AGENTS.md、00—15 分片、ARCHITECTURE、持续治理规则、业务回归保护及治理四件套已读取。00/02/04 与 ARCHITECTURE 在当前分支已更新；以其现行内容为准，历史快照不作为权威。施工文档列明的四份规则修订不再是未入库前置阻塞。
- 当前树覆盖复核：对 `git ls-files` 的 app/business/core/gesture/ocr-plugin/ocr-plugin-api 生产 `src/main` 下 Kotlin/AIDL/XML 逐条比对 `SOURCE-COVERAGE.txt`，结果 463 条唯一路径全部匹配当前树（436 Kotlin、6 AIDL、21 XML，无遗漏或陈旧路径）。这是文件清单一致性复核，不等同语义调用链完成。原清单路径长度按每行分隔符计为 37,355 字符；历史 FNV-1a32 `b818240c` 对应原审计树，不重算覆盖表身份。
- 当前 SHA CI：Freedom CI `47657028610` SUCCESS；实际 job 中架构/动作安全、全部六个 Gradle 测试任务、业务/手势结果门禁、Freedom 与 OCR 插件 APK 构建及配置的签名检查均成功；CodeQL 与发布 job 按 workflow 条件 SKIPPED。该 CI 仅验证 `d81fe086`，不代表后续变更或真机通过。
- 本地基线：`python3 tools/architecture/verify_boundaries.py --root . --show-advisories` PASS；`python3 -m unittest discover -s tools/architecture -p 'test_*.py'` 307 tests PASS。检测器列出的 advisory 及候选不能视作缺陷或删除授权。Gradle 本地任务尚未执行。
- P0 候选符号索引的当前源码补查（仅作为本地一次性反查输入，不提交生成表）：B-01 `AndroidRecoveryExecutionGate.assess` 在 `AiReplyObservationRuntime.kt` 的 12 处生产调用分别位于 `ensureAndroidRecoveryReady`、`handleInspectionSnapshot`、`handlePrivateStartupDetailOwnership`（2处）、`handleObservedPrivateDetail`（2处）、`privateDetailSearchReady`、`observedConflictSourceCurrent`、`verifyConfirmedPrivateReturn`、`scheduleReturnToSessionList`、`privateReadDeferralPageReady`、`tryDeferUnreadableVisualVisit`；同一方法混有恢复/回归/搜索及普通访问，故只可逐调用迁移，不能删除整个 gate。现有 `BusinessRecoveryAdmissionProtectionTest.AndroidRecoveryExecutionGateTest` 保持 READY、包/模式、Activity、窗口代次负向保护；P1/P2 需增补普通详情缺 Activity 合法搜索和真正恢复仍 fail-closed 的对照证据。
- B-08/B-15：`ModeRuntimePort.onAccessibilityServiceConnected` 的唯一生产实现为 AI、AccountBrowse、Nearby 三个 adapter；源码全仓无 adapter 该方法的生产调用。AppCompositionRoot 的 `connectRuntime` 实际调用 `RunSessionCoordinator.onAccessibilityServiceConnected`，后者经原路由重新观察，没有调用 ModeRuntimePort 连接 hook；`RunSessionLifecycleProtectionTest.pageDrivenStartAndReconnectWaitForFreshRoute` 断言 connect 只观察、不会调用业务 runtime 的 connected 回调。断连仍沿 `RunSessionCoordinator.stopPageRuntime(... runtime.onAccessibilityServiceDisconnected)` 真实通知旧 runtime。AI/浏览的 `onRunStarted` 已分别经 `preparePageSelectedStartup(...resumeInterruptedRun)` 和 `restoreRecoveryAfterServiceReconnect` 承接当前路由启动；需保留这两条有效续接及停止/代次门禁。AI 旧 connected hook 中的无参 `scheduleInitialObservation()` 是唯一生产调用；该无参函数还有大量既有测试调用，必须逐测试迁移并保留原断言后才可退役。
- B-16/B-17：`GestureExecutionPort.kt` 保留 2/3/4/5 参数重载；5 参数默认实现降级到较短重载，生产 `AndroidGestureDispatcher` 为平台实现。`GestureExecutionCoordinator.dispatchPreparedExecution` 在原任务租约边界注入精确 command ID、target-current 及 context 检查；Android dispatcher 只在连续手势首段调用 `canDispatch`，回调续段直接 `dispatchSegment(index + 1, ...)`，当前未对续段增加空间移动再授权。`releaseContinuedPointer` 的零距离、1ms、`willContinue=false` 安全释放路径应保留。`gesture/gesture-android` 当前无 test source set，Freedom CI 的 Gradle 测试命令也未包含该模块测试；现有 Runtime 测试只保护 coordinator 接口，不能冒充 Android 续段真实派发/释放测试。P1 须迁移端口 fixture 并加入可执行等效保护，或准确登记设备验证缺口。
- P0 其余优先旧链增量核对：B-23 的生产 `MomoSocialAdapter` 对结构读取、请求有效性及带 baseline ID 的发送确认重载均有显式 override；`ChatMessageReadCoordinator` 是这些重载的生产调用者。发送端实际消费三参 callback 的是 `AiReplyDraftCoordinator`→`ChatDraftSendPort`；任务书把旧两参发送端口写作 `ChatDraftInputPort` 与当前实际类型不符，生产旧两参入口在 `MomoSocialAdapter`/`MomoDraftTransactionController`，需以接口实际继承/接线逐项迁移，不能删 `ChatDraftInputPort.writeDraft/verifyDraft`。
- B-27：`MomoImageEntryPolicy.resolve`、`MomoAlbumSelectorInspector.resolve`、`MomoAlbumDirectoryInspector.resolveFreedom`、`MomoFreedomAlbumInspector.inspect` 当前可见调用在有效测试夹具，未发现生产调用；生产分别走 `resolveOwned`、`MomoAlbumSelectorInspector.inspect`、`resolveFreedomName`、`ownedSelectionTarget/ownedUnselectedTarget/ownedSendTarget`。这些是方法级退役候选，不等于删除其所在文件。`MomoAlbumDirectoryInspector.isConfirmed` 仍由 `MomoImageSendTransactionController` 生产消费，目录结构及新窗口证明必须 KEEP；`MomoFreedomAlbumInspector` 的其它 owned 方法也在实际相册执行路径调用。测试替换须保留错误窗口、重复项、树截断、选中数和目标新鲜性断言，不得整类清理。
- B-33/B-35：`FeedReturnVerificationPolicy.decide` 的当前生产调用位于 `AccountBrowseRuntime.observeFeedReturn` 并传入 `rootAvailable=true`；PAUSE_ROOT_UNAVAILABLE 仍有主动负例测试和 workflow 消费分支，暂不得删其缺 root 安全语义。`SocialBrowsePort.inspectFeedReturn` 与 `MomoSocialAdapter.override` 是全仓仅有的两个代码引用，`FeedReturnEvidence` 仅供该接口和 override 构造；当前没有生产 caller。列为 P4 的可退役旧链候选，须核对实际运行中替代的 `inspectFeed/captureVisibleFeedSnapshot/observeFeedReturn` 及接口外部合同后再删。
- B-37：`TaskPolicy` 被 `AiReplyDraftCoordinator` 生产消费；生产策略 registry 仍注册私聊/招呼策略。当前生产调用方式须按具体 `TaskPolicy` 成员核对，不能删除整个策略体系；`evaluateTrigger/perceptionConfig/recoveryDirective` 的显式调用目前仅见策略测试，作为方法级退役候选，保留真实使用的 `contextPolicy/modelContract` 及 registry。
- B-48—51：`MomoOcrVisualSymbolGuard.reconcile`、`MomoOcrTextSelector.selectPrimary` 当前调用存在于有效 OCR 回归测试；主 OCR 路径用 `reconcileWithTokens`。对 `reconcile` 可在等效迁移测试后移除旧包装；`MomoOcrTextSelector.kt` 是整个 selector 文件，未经单独整文件删除授权前保持 BLOCKED/不得伪报退役。`OcrPluginInstaller.downloadLatestPluginApk()`/`DEFAULT_PLUGIN_PACKAGE` 当前只有声明，主 UI 使用 `downloadPluginApk(packageName)`，但测试/兼容合同尚待精确确认。六个 `ic_floating_*.xml` 的代码/XML 搜索没有运行时引用；仓库唯一 `getIdentifier()` 是 `FreedomUi.kt` 查 Android 的 `alertTitle`，不是这些资源。仍须核对 manifest/资源别名、主题和实际构建打包；资源逐文件删除受单独整文件授权约束。B-36 的 AIDL/Manifest 是已登记宿主/插件合同，默认 KEEP；B-50 的配置/URI/codec 迁移属数据兼容，默认 KEEP，须保留升级回归。
- 本次 checkpoint 提交 `79ab2a133e4eec9080b5702526bfd00f99e99a3d` 的 Freedom CI `47658456735` 已 SUCCESS：架构、六个既有测试任务、两 APK 及适用签名检查成功，CodeQL/发布按条件跳过。远端 PP-DEV 已包含该 SHA；该 CI 不验证下述尚未实施的 HTA 代码。
- 当时状态记录：249 个 FULL_TEXT 项的调用链、213 个 PARTIAL 项正文/调用链、B-01—51 的部分caller/合同/测试映射未闭合；这些记录不因施工准入调整而核销，须由相关实施条目在改动前补证。该次检查时尚无 HTA 生产源码修改；后续 P1 状态以本检查点后续条目为准。
- 当前施工调度：已停止 P0 全仓补审。直接进入 P1；优先处理计划 §4 中已授权的执行权/页面就绪边界。每个具体修改前核对受影响调用者和保护测试，迁移与旧符号退役同批，完整验证后更新检查点和原子提交。

## P0/B9 历史候选符号反查增量（保留未核销状态，2026-12-06）

### P0/B9 文件补充核验：观测与校准展示（核验树 `a281722e70559f7cb6313e34c94d719bf6272426`）

| 文件 | 当前处置 | 调用、测试与职责证据 | 边界/剩余项 |
|---|---|---|---|
| `app/src/main/java/com/freedom/adapters/accessibility/android/AccessibilityEventFormatter.kt` | REVIEWED / KEEP / REUSE | `AndroidAccessibilityEventForwarder` 使用 `rawEventName`；`AndroidAccessibilityEventPipeline` 使用事件名、友好描述及源节点格式；`AndroidAccountBrowseWorkflow` 与 `AccountBrowseModeRuntimeAdapter` 共用 `sourceDetails`。`AndroidPageObservationProtectionTest.kt` 覆盖系统未提供坐标、节点 bounds/能力和“bounds 不是手指坐标”；`tools/architecture/test_observability.py` 明确要求 Workflow 和 Runtime Adapter 复用同一格式器。 | 仅为不可变源证据和事件展示格式；不能用格式化文本作页面准入、命中坐标或实际触摸证据。没有可替代的重复 formatter 证据，保留。 |
| `app/src/main/java/com/freedom/accessibility/gesture/GestureCalibrationController.kt` | REVIEWED / KEEP / REUSE | `AppCompositionRoot` 唯一构造并接入控制器；`FreedomAccessibilityService` 注册开始校准 action，`GestureCalibrationUiController` 是受控 UI 发起者，`GestureCalibrationPresentationPort` 定义 action 合同。控制器复核 Freedom 包、校准区域 bounds、运行上下文与忙状态，只调用共享 Gesture Host/API 并消费平台终态；`test_gesture_safety.py` 保护不依赖 Service、不直接构造 `GestureDescription`。 | 这是 Freedom 内部设备校准事务，有独立的校准区域和完成广播，不属于业务任务准入；其 GestureTuning 参数和用户校准契约保持不动。 |
| `app/src/main/java/com/freedom/adapters/accessibility/android/InspectorSearchBarView.kt` | REVIEWED / REUSE | 唯一 UI 类分别被 `NodeHierarchyOverlay`、`NodeBoundsHighlightOverlay` 实例化；两者接收 query/regex/attribute 回调并自行维护搜索投影。`test_page_observation.py` 检查同一组件复用、两处接线和页面检查限制。 | 该类只持有搜索控件局部输入/选择状态，不拥有节点遍历、选择结果或页面授权；不另复制同类搜索栏。 |
| `app/src/main/java/com/freedom/adapters/accessibility/android/FloatingRunLogWindow.kt` | BLOCKED（整文件退役范围） | 当前生产源码没有引用；`tools/architecture/test_lifecycle_recovery.py` 与 `test_observability.py` 均明确断言该窗口不可从主 `MonitorOverlay` 到达。文件仍含独立 overlay 生命周期/轮询实现，不能把“当前无调用”当作整文件删除授权。 | 按执行计划 §2，整文件删除需单独授权；本轮不改、不伪称已退役。候选仅记录，未来若获授权须核查 Manifest/反射/外部入口并迁移适用生命周期负例后整体删除。 |

本批仅补充 P0 审计记录；没有生产源码、测试、构建配置或规范变更。上表仅核销这四个文件的全文及直接引用范围，不减少全仓 PARTIAL/FULL_TEXT 计数，也不关闭任何 B 编号或 STG 对象。

### P0/B9 文件补充核验：应用注册、Service 生命周期与只读 Activity 恢复（核验树 `a281722e70559f7cb6313e34c94d719bf6272426`）

| 文件 | 当前处置 | 调用/接线/测试证据 | 保留的边界与结论 |
|---|---|---|---|
| `app/src/main/AndroidManifest.xml` | REVIEWED / KEEP | 逐读 Manifest。入口 Activity 为 `MainActivity`；真实无障碍服务由 `BIND_ACCESSIBILITY_SERVICE` 保护并加载 `accessibility_service_config`；`FloatingWindowHostService` 与 `MonitorKeepAliveService` 为非导出组件；FileProvider 非导出且仅授 URI；BootRecoveryReceiver 显式登记。签名级 `BIND_OCR_PLUGIN` 权限及 OCR/package/launcher visibility 查询均为实际安装/IPC 合同。 | 不存在 `FloatingRunLogWindow` 组件注册。现有权限、组件导出属性、服务和 provider 合同都不是普通冗余门禁；无 Manifest 变更授权，保留。 |
| `app/src/main/java/com/freedom/accessibility/FreedomAccessibilityService.kt` | REVIEWED / KEEP；B-14 进入 P1 验证 | 完读 435 行并回读 `AppCompositionRoot` 接线。Service 事件回调仅转发给 `AndroidAccessibilityEventForwarder`；连接时注册 receiver、建立订阅并路由至 `RunSessionCoordinator`；窗口变更先记录旧窗口代次，再通知窗口/Activity证据失效、清理节点高亮，随后使 `TargetAppReadiness` 失效并提交统一导航观察；中断/销毁路径停止只读恢复、清理代次相关观测，并在 adapter/receiver teardown 前关闭路由释放租约。`addLog/addDiagnosticLog` 对未配对样本仅保留兼容 fallback，且不为日志强制初始化 Adapter。 | Service lifecycle 和事件顺序含系统安全、当前窗/坐标失效、代次及资源清理事实；B-14 的业务 readiness 与合法父子事务连续性只能在 P1 以完整调用链做 MOVE，不得删除真实窗变化或停止/销毁撤权。 |
| `app/src/main/java/com/freedom/adapters/accessibility/android/AndroidForegroundActivityRecoveryCoordinator.kt` | REVIEWED / KEEP / REUSE | 全文与 `AppCompositionRoot.kt:531–555,598–602` 接线已核；Service 在连接、窗口变更、运行/目标变化时启动、重启或停止。`AndroidServiceLifecycleProtectionTest.kt:489–654` 的 7 个测试覆盖同窗双样本、调度器拒绝后可重试、窗口变化重置、平台事件证据、不具 Usage Access 时不恢复、断开/停止隔离旧回调及窗口转换重采样。Coordinator 仅将已证明且当前窗口/代次一致的 Activity 只读证据交给 tracker；没有 UI、动作或租约注入。 | 保留 350ms 稳定样本、350ms 窗口 settle、5s 重试及失败证据日志；Usage 权限缺失只产生 Pending 和受控重试，不伪造 Activity，也不单独裁决主业务/子业务准入。 |

以上只核销三文件的正文、服务注册/接线与直接回归范围；未减少 249 FULL_TEXT/213 PARTIAL 基线计数，也未关闭 B-14。记录时 P1 尚未开始；随后施工准入已按用户最新指令调整。

- 接续核验：本地 `PP-DEV`、`origin/PP-DEV` 与 GitHub 远端分支均为 `26cefa0ab848cf75d49cbd1865e2e57a03991559`；工作区在本次检查前干净。该检查点提交的 CI `47659379623` 已 SUCCESS：架构/资源检查、完整 Gradle 测试及结果门禁、Freedom/OCR 两 APK 构建及适用签名检查成功；CodeQL/发布按 workflow 条件跳过。此 CI 不证明未施工的 HTA 行为或真机结果。
- 早期候选提取使用 Unicode `\b`，会漏掉直接邻接中文的源码标识符，原 `/tmp/hta-p0-b-symbol-locations.tsv` 的60/57计数已废弃、不用于裁决。改用 ASCII 标识符边界重扫执行计划 §5，生成 `/tmp/hta-p0-b51-map-ascii.tsv`：51项均有对应记录，124个候选词在当前跟踪树逐条定位。候选含部分通用类型名称，不等同124项不同旧实现；该索引可导航定义、生产/测试及部分构建引用，含注释和类型词法命中，须逐项回读真实调用上下文。常用复核命令：`git grep -n -w '<symbol>' HEAD -- '*.kt' '*.java' '*.xml' '*.aidl' '*.kts'`，随后核对 import/alias、override、函数引用、构造/DI、Manifest/AIDL/XML、测试 fixture、字符串/序列化和 Gradle sourceSets。
- 索引已具体确认若干候选并与实际接线核对：`SocialBrowsePort.inspectFeedReturn` 只有接口 `business/src/main/kotlin/com/freedom/features/accountbrowse/ports/SocialBrowsePort.kt:257` 与 override `app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt:1508` 两个代码引用；目前仍须完整核对替代调用链和外部合同后才可退役。`TaskPolicy` 实际生产消费点在 `AiReplyDraftCoordinator`，两个策略和 registry 仍在生产接线；条目中拟退役成员不得外推成删除整个策略体系。`AndroidGestureDispatcher` 由 `AndroidAccessibilityGateway` 建立为实际平台实现，`GestureExecutionCoordinator` 是队列/租约事实消费方，不能只用 Runtime 测试代替平台段验证。B-08/B-15 的 adapter hook、实际 `RunSessionCoordinator` 服务连接路由及“不调用 adapter connected hook”的保护断言已在上文逐项记录。
- B-23 的接口和真实生产消费者复核仍按实际接口类型处理：消息阶段接口由 `ChatMessageReadCoordinator` 消费；三参数发送确认回调由 `AiReplyDraftCoordinator` → `ChatDraftSendPort` 消费，不能按执行计划中的旧名误删 `ChatDraftInputPort`。B-27 旧方法虽有测试使用，仍需在等效迁移并保留错误窗口/重复项/截断树/选择数/目标新鲜性保护后再处置。B-36/B-50 继续保留IPC/数据兼容边界；B-48 选择器整文件和 B-51 每个 drawable 都受单独整文件删除门禁，当前未删除。
- 历史状态：当时未完成的逐文件语义/caller闭环及 B/STG 逐项核销保持未完成。后续用户已结束独立 P0 阶段；这些缺口不阻止 P1，具体改动前仍须针对性补证。不得将阶段结束描述为审计完成或把候选符号视作已证冗余。
- 全量词法符号索引已生成于临时路径 `/tmp/hta-p0-reverse-symbol-index.jsonl.gz`，覆盖当前跟踪的519个 Kotlin/Java/AIDL/XML/KTS/Gradle文件，索引30,207个标识符、23,079个生产/接口/配置声明及其代码引用位置，压缩体积3,977,064字节；同时保留 HTA 条目候选引用表 `/tmp/hta-p0-b-target-references.tsv`。该索引是固定当前树的一次性反查输入，不提交仓库。它提供逐词法声明/引用定位，不是Kotlin编译器解析结果；仍需逐符号回读解决同名重载、扩展函数/别名、动态字符串、反射、生成/构建与外部合同语义。不能按索引零命中裁定退役。
- 按索引核对了 B-51 的资源测试与构建治理引用：六个 `ic_floating_*.xml` 无生产资源调用，但 `tools/architecture/test_observability.py:831`、`test_lifecycle_recovery.py:1265–1276` 对菜单不再使用这些资源有显式断言，`pp_r00_freeze.json` 仍登记文件身份。它们因整文件删除需单独授权而暂 KEEP/BLOCKED，不得称为已删除；这些架构负例不赋予运行时职责。Workflow `android-build.yml` 的实际门禁为边界 unittest 与 `verify_boundaries.py`、business/core/gesture-core/gesture-runtime/app/ocr-plugin 六个测试任务及结果门禁、Freedom/OCR 两APK构建/适用签名检查；`gesture-android` 没有独立Gradle test source set，不能把 coordinator 测试等同真实平台段测试。
- 进度检查点提交 `61f687b0852cbdb734de59c8d48e204841cb86bc` 已推送到 `PP-DEV`，远端回读一致；Freedom CI `47659994350` SUCCESS（架构/资源、六个Gradle测试及结果门禁、两APK构建和适用签名均成功；CodeQL/发布按条件跳过）。该只含检查点文档的CI不证明源码审查退出、HTA行为或真机。

### STG 36 项稳定对象 → HTA 批次映射（仅映射，不核销）

下列编号及责任说明继承 `docs/tasks/active/FRDM-STG-subtransaction-governance.md` §6.1 的原36行表，稳定编号不变。此映射明确后续施工归属，不代替逐对象调用链复核/处置及验证。

| STG 对象 | HTA批次 | 施工落点 |
|---|---|---|
| 01 私聊详情 | P1/P2 | 入口与父租约 P1；普通阅读/绑定 P2 |
| 02 私聊头像 | P2/P3 | 私聊身份事务衔接 P2；共享资料采集 P3 |
| 03 私聊资料 | P3 | 共享资料页、身份及返回执行 |
| 04 历史搜索 | P2 | 局部搜索、历史边界与访问隔离 |
| 05 私聊 OCR | P2/P5 | 消费调用迁移 P2；旧接口治理 P5 |
| 06 私聊文字 | P2 | 草稿、绑定发送与确认回执 |
| 07 私聊图片 | P4 | 图片选择、发送与真实结果 |
| 08 图片重试 | P4 | 发送前核验、有限重试及终态 |
| 09 消息拦截 | P4 | 局部状态、弹窗与原会话返回 |
| 10 私聊返回 | P2 | 私聊会话返回及确认 |
| 11 招呼入口搜索 | P2 | 主列表入口定位与实际派发 |
| 12 招呼卡片 | P2 | 卡片入口重复准入迁移 |
| 13 招呼头像 | P3 | 资料身份采集共享执行 |
| 14 招呼资料 | P3 | 共享资料页、身份及返回执行 |
| 15 招呼详情 | P2 | 阅读、绑定、写入职责分层 |
| 16 招呼补采ID | P3 | 共享采集及迟到结果隔离 |
| 17 招呼 OCR | P2/P5 | 读取回调迁移 P2；旧接口治理 P5 |
| 18 招呼回复 | P2 | 验证身份、发送确认与持久化 |
| 19 返回招呼列表 | P2 | 真实列表确认与原账本 |
| 20 招呼退至私聊 | P2 | 原有优先级返回及交接 |
| 21 附近资料 | P1/P3 | 导航归属 P1；共享资料投影 P3 |
| 22 个人动态 | P3 | 复用唯一动态浏览宿主 |
| 23 附近返回 | P1/P3 | 授权及真实派发 P1；附近父页确认 P3 |
| 24 附近误入恢复 | P1/P3 | 归属/恢复证明 P1；附近业务消费 P3 |
| 25 公共动态详情 | P1/P4 | 正常访问准入 P1；阅读/返回闭环 P4 |
| 26 图片详情 | P1/P4 | 页面准入 P1；图片位置与回返 P4 |
| 27 视频详情 | P1/P4 | 页面准入 P1；媒体内容及回返 P4 |
| 28 评论 | P4 | 子页结果、关闭及父页确认 |
| 29 丰富度 | P4 | 内容评分与动作结果语义 |
| 30 动态位置恢复 | P1/P4 | 恢复与正常准入边界 P1；位置闭环 P4 |
| 31 动态返回 | P1/P4 | 动作授权 P1；原位置及推进确认 P4 |
| 32 弹窗 | P1/P4 | 安全动作边界 P1；结果事实 P4 |
| 33 导航 | P1/P3/P4 | 统一归属/派发 P1；业务目标确认由P3/P4消费 |
| 34 节点复核 | P1/P4 | 租约及最终实时安全 P1；结果消费 P4 |
| 35 恢复 | P1/P5 | 正常/恢复准入边界 P1；剩余旧链复核 P5 |
| 36 手势 | P1/P4/P6 | 执行安全 P1；子事务消费 P4；集中退化/设备验收 P6 |

状态仍为“已映射、未逐项核销”。P0 后续还需给每项补实际当前 callers、权威宿主、保留的安全事实、迁移或BLOCKED条件及测试依据；ST-G01—11 与36对象的批次映射已列在本检查点，但尚未通过逐项语义和测试核验。

### ST-G01—G11 → HTA 编号/批次映射（仅映射，不核销）

| STG问题 | HTA编号与批次映射 |
|---|---|
| ST-G01 资料页识别/ID自证门槛 | B-01/B-10/B-12；P1/P2/P3 |
| ST-G02 资料ID采集平行执行链 | B-10/B-12；P3 |
| ST-G03 招呼入口卡片重复准入 | B-13；P2 |
| ST-G04 聊天详情重复指纹 | B-05；P2 |
| ST-G05 私聊正常接管与局部readiness耦合 | B-01/B-04；P1/P2 |
| ST-G06 招呼阅读/身份绑定/回调耦合 | B-02/B-03/B-09；P2 |
| ST-G07 附近动态数量未知按原规则返回 | B-10；P3（KEEP原规则） |
| ST-G08 正常动态子页被异常恢复稳定样本阻断 | B-06/B-29；P1/P4 |
| ST-G09 读取、窗口与内容评分职责混合 | B-20/B-28/B-34；P4 |
| ST-G10 普通/图片/视频局部身份与Activity耦合 | B-06/B-29；P1/P4 |
| ST-G11 附近入口导航ticket/Activity匹配脱节 | B-07/B-14/B-26；P1/P3 |

编号映射从 STG 与 HTA 执行计划原条目建立，尚未替代当前调用链回读、逐项最终处置或验收。若回读发现责任归属与映射不符，更新实际证据和映射，不改稳定编号。

### B-38 / B-42 当前树调用链增量（均待施工/退役验收）

- B-38 `NodeSelector.matches` 实际搜索消费者为 `NodeTreeIndex.kt:249` 与 `NodeLocatorCandidateBuilder.kt:97,213`；诊断消费者 `NodeSelectorExplainer.kt:43` 经 `NodeSelector.criteria()` 收集逐条件 matched/cumulative/near-miss，而 `MomoSayHiAccessibilityInspector.kt:214` 以该结果输出只读诊断。`matches` 是短路布尔路径，`criteria` 是需完整逐条件计数的诊断路径，不是纯重复可直接删一份。测试 `NodeQueryProtectionTest.kt:399–417` 对常见捕获/未捕获文本保护两者等价；仍需覆盖所有字段、anyOf/noneOf、短路/查询预算及诊断统计，P5只能抽取共享逐字段谓词且保留各自遍历/输出合同，不合并diagnostic scan与生产查找。
- B-42 `MomoChatSampleArchiveDataStore.packageVerifiedArchive` 唯一正常封存生产接线到 `MomoChatSampleArchivePackager.packageVerifiedArchive`；同一DataStore的 `recoverPendingRuns` 到 `SessionSampleArchiveRecovery.recoverPendingRuns` 是异常恢复生产接线。两个 writer 都进行manifest目录校验、磁盘空间检查、递归写ZIP及封存完整性核验，但生命周期不同：正常路径直接发布目标ZIP并失败删除；恢复路径写临时ZIP、备份/原子替换、重验后才删原目录并清owner marker，还处理先前已发布archive与活动run。结论为 P5 复用底层目录写入/校验事实候选，保留各自事务外壳、owner marker、备份/恢复及原始目录清理次序，不删除两个有效入口。现有 `RunDiagnosticsStabilityTest.kt` 的 `SessionSampleArchiveIntegrityTest` 与 `SessionSampleArchiveRecoveryTest` 验证共享manifest/完整性、旧进程、近期unowned、已发布ZIP和恢复清理；正常`packageVerifiedArchive`直接成功闭环覆盖仍须确认。
- 最新映射提交 `634382912ebd758f88eace05fbadad2a9ebf1e1c` 已推送且远端回读一致；Freedom CI `47660571901` SUCCESS，架构/资源、六个测试任务/结果门禁、两APK及适用签名成功，CodeQL/发布按条件跳过。此CI验证当前提交，不改变P0审计未完成结论。
- B-43 生产调用路径已读回：`FreedomAccessibilityService.addLog/addDiagnosticLog:329–343` → `MomoSocialAdapter.recordRuntimeLog` → `MomoChatSessionSampleStore.recordRuntimeLog:209`；后者仅在本地sample仍接收记录且 `diagnosticRunId == null` 时追加有界、脱敏JSONL fallback，配对canonical run不会重复入库。需核对所有新建sample是否仍允许无canonical run ID后再裁决删除。JSON/TXT/XML样本节点树有独立导出格式/预算，不因诊断ZIP另含统一树而删除历史证据。
- B-44 当前 `RunIncidentEvidencePolicy.hasWindowOnlyTriggerEvidence` 由 `RunIncidentEvidenceStore`关联/复核及 `AppCompositionRoot`截图/节点树现场只读取证消费；规则要求producer声明、真实目标包、window ID、generation相容及具体触发类型允许缺Activity的真实现场证据，consumer仍比对当前窗口/代次并拒绝错窗。单测 `RunDiagnosticsStabilityTest.kt:75–81` 覆盖缺来源、换代次、错action/task和UNKNOWN结果。此为只读取证，不是动作或页面授权；状态为 KEEP/REUSE，不伪造Activity或放宽写权。
- B-45 `RunIncidentAiExport` 为 `internal object`；`writeSelectedRun`只有定义及3处稳定性测试，没有应用生产caller。`Selection`仍由`writeSealedRun`实现筛选；wrapper另要求非空筛选、同run、已封存源、目的目录位于sealed源外且不存在，再创建不修改canonical index/时间线的外部视图。不能只凭无生产调用删除测试或安全约束；P5先确认该受测内部能力是否保留，如退役wrapper则将正负合同迁移到唯一剩余入口后，再检查Selection功能无独立用户/调用合同。
- B-41 增量核验：`MonitorStore.addLog`仍在 `MonitorStore.kt:378` 对未类型化历史日志调用 `RunDiagnosticsManager.recordLog`，后者 `RunDiagnosticsManager.kt:466–472` 调用 `RunLogBudgetPolicy.toEvent`；有结构化来源的producer则经 `recordInput/recordTypedInput` (`RunDiagnosticsManager.kt:518–532,617–661`)。所以 `recordLogWithOrigin/toEvent` 仍有生产兼容消费者，不可直接删；P5按producer迁移结构输入后再重查，保留历史schema v1和 `LogTextFormatter` 展示。诊断reason文案不应反向成为新业务控制输入。
- 最新映射提交 `634382912ebd758f88eace05fbadad2a9ebf1e1c` 已推送且远端回读一致；Freedom CI `47660571901` SUCCESS，架构/资源、六个测试任务/结果门禁、两APK及适用签名成功，CodeQL/发布按条件跳过。此CI验证当前提交，不改变P0审计未完成结论。

### B-01—B-51 历史处置目的地矩阵（未核销项按施工条目补证）

这里把执行计划 §5 的预裁决与第1—8轮逐项材料转成当前施工目的地；相应基线行号见 `evidence/B1-checkpoint.txt` 至 `B8-checkpoint.txt`，当前标识符位置索引见 `/tmp/hta-p0-b51-map-ascii.tsv`。此表是按当前代码/旧证据建立的工作裁决，不代表任何代码已退役；标“条件”或“阻塞”表示要在指定批次满足先决证据，不能把候选作删除授权。

| 编号 | 目的地 | 当前裁决 | 核销前剩余条件 |
|---|---|---|---|
| B-01 | P1/P2 | MOVE | 逐点区分12个恢复gate调用的主准入/正常访问/真正恢复；测试恢复缺证据仍拒绝 |
| B-02 | P2 | MOVE | 普通搜索与身份/发送绑定分离；核对全部ChatPageSnapshot/窗口消费者 |
| B-03 | P2 | MOVE | 阅读/绑定/发送/异步回调分层；错ID、换行、跨代与未确认发送负例 |
| B-04 | P1 | MOVE/REMOVE_DUP | 证明冷启动详情只读，正式入口/手动已授权/恢复三路仍成立 |
| B-05 | P2 | REMOVE_DUP | 迁移两处真实消费者并保持替代结构主备路径和夹具等效 |
| B-06 | P1/P4 | MOVE | 所有业务许可逐调用迁移，不删真实命令/媒体目标安全 |
| B-07 | P1 | MOVE | 归属与触摸暂停分离，保留用户触摸动作拦截 |
| B-08 | P1 | 条件RETIRE_UNUSED | 清点hook及无参schedule的生产、测试、函数引用；等效迁移fixture |
| B-09 | P2 | 条件RETIRE_UNUSED | 证明三转发无独立外部/模块合同；保留offscreen locator语义 |
| B-10 | P3 | KEEP+MOVE | 保留共享PersonalDynamicVisit；采集ID与动态访问来源契约实测等效 |
| B-11 | P3 | BLOCKED/规则冲突 | X02系统BACK与现行02/04冲突；需真实关闭组件/最终授权，禁止扩例外 |
| B-12 | P3 | REUSE/条件退役 | `permitsIdentityProfileScroll` 为生产使用；旧pending permit全调用核验后再删 |
| B-13 | P2 | MOVE | 保留唯一close_container/列表、稳定位置及动作实时授权 |
| B-14 | P1 | MOVE | 保留真窗口代次/旧坐标失效；不得将窗口变化等同主租约撤销 |
| B-15 | P1 | 条件RETIRE_UNUSED | 清点override/测试hook与页面选择恢复；停止标记/持久checkpoint负例 |
| B-16 | P1/P4 | 条件RETIRE_UNUSED | 迁移所有2/3/4/5参实现和fixture；首段实际平台回执不退化 |
| B-17 | P1 | KEEP/待安全裁决 | 先证明续段撤权与平台释放契约；不改手势算法/轨迹/安全释放 |
| B-18 | P4 | MOVE/安全边界待核 | 允许仅已授权、真实且安全的弹窗局部关闭；敏感/未知仍拒绝 |
| B-19 | P4 | MOVE | 区分未派发/未知/真实执行；预算及不可重放回执保护 |
| B-20 | P4 | MOVE | 迁移所有字符串控制流consumer至结构化事实；未知遮挡不放行 |
| B-21 | P2 | MOVE | 缺输入区时只允许合法身份观察；身份、会话、窗口负例不变 |
| B-22 | P1/P2 | REUSE/MOVE | 保留主入口识别和实际需要的语义薄层；陈旧/错窗不可保持 |
| B-23 | P2/P5 | 条件RETIRE_UNUSED | 按ChatMessagePort/ChatDraftSendPort真实类型核查各重载及全部fixture |
| B-24 | P4 | MOVE | 结构化区分撤销未派发与已执行取消，不按reason字符串重放 |
| B-25 | P2 | REMOVE_DUP/MOVE | 等效合并同步前置Activity检查；保留异步/最终派发新鲜目标复核 |
| B-26 | P1/P3 | KEEP/MOVE待证 | 先证上游所有冷启动/恢复来源的严格fingerprint与task id约束 |
| B-27 | P4 | 方法级条件退役 | 保留生产selector inspect、目录确认和owned targets；测试等效迁移 |
| B-28 | P4 | MOVE | 正常业务缺Activity仍须真实新图/基线/追加图片行，UNKNOWN不得成功 |
| B-29 | P1/P4 | BLOCKED/MOVE待证 | 页面指纹受保护；授权范围外Activity/视频身份改变需独立裁决 |
| B-30 | P4 | REUSE/REMOVE_DUP | 共享RecoveryScheduler读退避值；保持500–30000ms原序列和settle节律 |
| B-31 | P4 | MOVE | 安全目标失败改结构化事实，维持3次预算、双样本重启及序列化 |
| B-32 | P1/P5 | KEEP，重复时复用 | 证实同一checkpoint/observation重复裁决才移除一层；双样本不变 |
| B-33 | P4 | 条件RETIRE_UNUSED | 除已确认唯一生产调用外查全入口与测试；缺root仍等待重检 |
| B-34 | P4/P5 | MOVE | 迁移producer消费到结构化真实动作/触摸，保留未知和原日志schema |
| B-35 | P4/P5 | 条件RETIRE_UNUSED | 核对替代feed snapshot/位置确认和外部合同后才能删接口/DTO |
| B-36 | P5 | KEEP/BLOCKED | 旧service binder、AIDL及manifest action仍活动；兼容/版本授权未解除 |
| B-37 | P5 | 方法级条件退役 | 只可清理已证无生产消费者的TaskPolicy成员，不删registry/实际合同 |
| B-38 | P5 | REUSE/REMOVE_DUP候选 | 共享criterion谓词但保留短路查找、完整诊断计数/预算/输出 |
| B-39 | P5 | KEEP/REUSE待证 | 各自单窗、多窗、路径、UI展开/隐藏与命中合同先对比 |
| B-40 | P5 | 条件RETIRE_UNUSED | 只清旧全屏方法/专用状态；保留单节点、交互可视化及层级/快照 |
| B-41 | P5 | MOVE/KEEP | 逐producer核结构事件；保留历史schema v1、展示formatter与预算 |
| B-42 | P5 | 复用ZIP写入/验证候选 | 只合并相同目录打包事实，保留正常与crash-recovery事务外壳 |
| B-43 | P5 | KEEP/条件退役 | 当前service→sample store仅对`diagnosticRunId == null`保留旧样本日志fallback；paired canonical run不重复；证明无unpaired sample合同前KEEP |
| B-44 | P1/P5 | KEEP/REUSE | window-only证据由root及evidence store消费；缺Activity仅在生产事件身份够强时允许只读取证，其余仍拒绝 |
| B-45 | P5 | KEEP/条件退役 | 无生产调用但筛选视图保持sealed源不变且有测试；确认无支持合同并迁移验证后再删wrapper |
| B-46 | P4 | REUSE/MOVE | 共享事实扫描不升格普通探测为安全放行；保留完整性/真实目标 |
| B-47 | P2/P5 | REMOVE_DUP/REUSE | 共用规范化/词表但保留精确与宽匹配差异和正文安全夹具 |
| B-48 | P5 | 方法级条件退役 | `reconcileWithTokens`主链保留；选择器整个文件删除单独受限 |
| B-49 | P5 | 条件RETIRE_UNUSED | 当前UI按包名下载；确认旧包装/常量无外部合同及测试用途 |
| B-50 | P5 | KEEP | 设置/URI/codec升级迁移及用户数据兼容不能按死代码删除 |
| B-51 | P5 | KEEP/BLOCKED | 六资源无生产引用但整文件删除需单独授权；保留现存负例与冻结清单 |

- B-43 生产调用路径已读回：`FreedomAccessibilityService.addLog/addDiagnosticLog:329–343` → `MomoSocialAdapter.recordRuntimeLog` → `MomoChatSessionSampleStore.recordRuntimeLog:209`；后者仅在本地sample仍接收记录且 `diagnosticRunId == null` 时追加有界、脱敏JSONL fallback，配对canonical run不会重复入库。需核对所有新建sample是否仍允许无canonical run ID后再裁决删除。JSON/TXT/XML样本节点树有独立导出格式/预算，不因诊断ZIP另含统一树而删除历史证据。
- B-44 当前 `RunIncidentEvidencePolicy.hasWindowOnlyTriggerEvidence` 由 `RunIncidentEvidenceStore`关联/复核及 `AppCompositionRoot`截图/节点树现场只读取证消费；规则要求producer声明、真实目标包、window ID、generation相容及具体触发类型允许缺Activity的真实现场证据，consumer仍比对当前窗口/代次并拒绝错窗。单测 `RunDiagnosticsStabilityTest.kt:75–81` 覆盖缺来源、换代次、错action/task和UNKNOWN结果。此为只读取证，不是动作或页面授权；状态为 KEEP/REUSE，不伪造Activity或放宽写权。
- B-45 `RunIncidentAiExport` 为 `internal object`；`writeSelectedRun`只有定义及3处稳定性测试，没有应用生产caller。`Selection`仍由`writeSealedRun`实现筛选；wrapper另要求非空筛选、同run、已封存源、目的目录位于sealed源外且不存在，再创建不修改canonical index/时间线的外部视图。不能只凭无生产调用删除测试或安全约束；P5先确认该受测内部能力是否保留，如退役wrapper则将正负合同迁移到唯一剩余入口后，再检查Selection功能无独立用户/调用合同。
- B-41 增量核验：`MonitorStore.addLog`仍在 `MonitorStore.kt:378` 对未类型化历史日志调用 `RunDiagnosticsManager.recordLog`，后者 `RunDiagnosticsManager.kt:466–472` 调用 `RunLogBudgetPolicy.toEvent`；有结构化来源的producer则经 `recordInput/recordTypedInput` (`RunDiagnosticsManager.kt:518–532,617–661`)。所以旧字符串入口仍有生产兼容消费者，不可直接删；P5按producer迁移结构输入后再重查，保留历史schema v1和 `LogTextFormatter` 展示。诊断reason文案不应反向成为新业务控制输入。
- 提交 `6c77ec28c25902cb10d9e696a5f8c668c11c8bc1` 的 CI `47661061705` SUCCESS：架构/资源、完整Gradle测试/结果门禁、两APK及适用签名成功；CodeQL/发布条件跳过。没有生产代码改动或真机验证。

最终P0裁决尚未完成：上述矩阵仍有多项引用/合同/测试条件未闭合，故“条件退役”不等于准许越过保护范围删除。
- 本文件为专项滚动接续入口，不替代 docs/audits 下治理四件套；实际施工时按现行治理规则更新权威台账，避免另立长期平行账本。

### P0/B9 接续增量：CI、B08/B09/B15/B16/B17 反向调用核验（2026-12-06）

- 接手复核：工作区干净，分支 `PP-DEV`；`git fetch origin +refs/heads/PP-DEV:refs/remotes/origin/PP-DEV` 后本地 HEAD 与 `origin/PP-DEV` 同为 `7007ad6122173040ff3a528db7107e8235b09586`。先前普通 `git fetch origin PP-DEV` 只更新 FETCH_HEAD，未更新 remote-tracking ref；这次显式 refspec 已修正并验证，无分叉/未提交改动。
- 当前 SHA CI `47661742891` SUCCESS。Group 1 架构/资源；Group 2/3 所有模块测试、Gesture Core 与业务结果门禁；Group 4 Freedom 与 OCR debug APK、适用签名检查均通过。CodeQL按条件跳过。此为本提交文档变更的 CI，不作为 HTA源码施工/设备验收证据。
- **B-08/B-15 引用闭环（生产链与测试引用分开）**：当前源码 `ModeRuntimePort.onAccessibilityServiceConnected` 的生产 override 为 AI、AccountBrowse、Nearby 三 adapter；唯一生产服务连接入口为 `AppCompositionRoot.connectRuntime -> RunSessionCoordinator.onAccessibilityServiceConnected`，其路由只重观察/选择页面，未调用上述 adapter hook。`RunSessionCoordinator`仍在真正断连时调用当前runtime的 `onAccessibilityServiceDisconnected`，不能随旧连接hook一起删。AI hook中的唯一生产 `scheduleInitialObservation()` 调用不可达；该无参函数在 `AiReplyObservationRuntimeProtectionTest`、`PrivateMessagesGoldenClosureTest`、`ReceivedGreetingsGoldenClosureTest` 等测试多次直接调用。AccountBrowse/Nearby的重连接逻辑还各自包含旧租约续接；当前 `onRunStarted` 页面选择链和持久恢复入口另有有效调用。结论：hook、AI无参入口及专属 `awaitingServiceReconnect/restoreRecoveryAfterServiceReconnect` 只能在P1先将测试fixture迁移到已接线页面选择入口、并证明停止/检查点/冷启动/真实恢复及断连保护后同批退役；保留统一断连清理、RunSessionCoordinator实际入口、当前page-selected启动及恢复实现。检索：`git grep -n -E 'scheduleInitialObservation|onAccessibilityServiceConnected|onAccessibilityServiceDisconnected|pageSelectedStartup|ensureMessageWorkArea' HEAD -- '*.kt' '*.java' '*.xml' '*.aidl' '*.kts'`；接线在 `AppCompositionRoot.kt:1418`、协调器 `RunSessionCoordinator.kt:592–617`，结果保护 `RunSessionLifecycleProtectionTest.kt:193–230`。
- **B-09 精确裁决**：`ReceivedGreetingsChatEvidence.kt` 的三个函数 `matchesReceivedGreetingsChatHeader`、`collectReceivedGreetingsChatWindowEvidence`、`verifyReceivedGreetingsChatWindowEvidence` 均是委托给 `AiReplyPageEvidence.kt` 中 `chatHeaderMatchMode/collectChatWindowEvidence/verifyChatWindowEvidence` 的薄层；唯一生产consumer为 `AiReplyObservationRuntime.inspectGreetingChatAdmission` (`:1104–1109`)，三组实际负例/正例位于 `ReceivedGreetingsGoldenClosureTest.kt:485–588`。P2可迁移该runtime调用与测试到共享owner，实际删除三个转发函数；不得删除整文件或把unique `hasOffscreenGreetingChatLocators`（同文件另有runtime多处生产调用、明确延迟离屏locators admission，保护路径及树完整性）一并删除。必须原样保留wrong package/window/session/title拒绝和offscreen延迟断言；现阶段尚未退役。
- **B-16/B-17 执行链核验**：全仓唯一平台 `GestureExecutionPort` 实现为 `gesture/gesture-android/.../AndroidGestureDispatcher.kt`，经 `AndroidAccessibilityGateway` 接入；`GestureExecutionCoordinator` 在原有command/lease边界向5参数入口传递精确 command ID 与`canDispatch`。接口仍有2/3/4/5参数默认重载，2–4参默认实现会降级/丢失commandId；生产使用5参由Android override接收，测试fake数量需在P1迁移前逐一核。Android平台实现：连续手势仅index=0调用`canDispatch`；后续`dispatchSegment(index+1)`在前段完成callback中直接派发，未重验撤权；`releaseContinuedPointer`通过零距离1ms、`willContinue=false`的实际平台stroke闭合仍按下的pointer，是保护所需动作，不得因canDispatch拒绝而省略释放。`gesture-android`模块 `build.gradle.kts`只选入4个Android主源码、无test sourceSet；CI没有该模块JUnit任务，Runtime mock测试不能冒充真实平台链验证。P1需保留算法/轨迹/时间/释放，建立执行期拒绝后“只释放、不新增空间移动”的等效可执行验证；若当前测试环境不能构造平台手势回调，明示设备待验，不用假测试声称已覆盖平台实现。
- 【历史记录，已由用户后续调度指令取代】当时本轮仅更新检查点，曾记录 P0/B9 未达旧退出条件并要求继续全仓补审。该退出条件现已结束为独立阶段；未完成的463条文件调用核查、213 PARTIAL 与249 FULL_TEXT记录继续保持未核销，并依当前执行计划下沉至相关施工条目；本历史句不再限制 P1。

### P0/B9 接续增量：B01 逐调用分类与 B49 公共调用边界（2026-12-06）

- **B-01 12个调用逐点分类**（旧 gate 本身不可整类删除）：
  - `ensureAndroidRecoveryReady`（`AiReplyObservationRuntime.kt:1642`）是持久恢复的 live Android READY 闸门，KEEP；不可替换成普通页面准入。
  - `handleInspectionSnapshot`（`:1969`）是已验证收到招呼主列表之后的普通列表进入首动作安全观察，保留当前包/实时READY及拒绝后只读等待，迁移为“父任务/主入口已授权 + 动作实时保护”，不依赖异常恢复总闸。
  - `handlePrivateStartupDetailOwnership`（`:4133,4193`）把“真正待恢复列表”与“历史/已选择任务下手动观察详情”共享 gate；仅`pendingListRecovery`仍受恢复gate，其余合法已有任务的只读身份准备移到普通访问READY，保留双样本、路由、任务租约、窗口及无绑定不读/不写。
  - `handleObservedPrivateDetail`（`:4408,4464`）是已持有或待确认的观察详情业务访问/身份回返；保留任务lease、同窗会话、当前主任务和触摸保护，普通详情缺Activity不能被异常恢复READY阻断；返回/跨窗仍要求既有真实来源身份及精确窗口。
  - `privateDetailSearchReady`（`:6719`）合法私聊子事务内只读搜索准备，允许输入子控件未就绪时在同页安全搜索；不放开联系人绑定与发送资格。
  - `observedConflictSourceCurrent`（`:9848`）仅给已观察冲突详情的安全返回源当前证据使用；保留原绑定、相同包/window/session、未发送、未触摸和访问lease，移除多余恢复业务READY后仍要由真实当前派发安全复核。
  - `verifyConfirmedPrivateReturn`（`:10126`）、`scheduleReturnToSessionList`延迟执行的ObservedVisit二次确认（`:10260`）及 `privateReadDeferralPageReady`（`:11011`）是已有私聊访问的完成/局部阅读/返回验证；保留同window/session、发送与读取义务和父列表确认；仅恢复事务保留Recovery READY。
  - `tryDeferUnreadableVisualVisit`（`:11039`，另一判定在`:11011`）是有界未读视觉样本重检/安全返回安排；普通详情只读不应要求恢复专用Activity，但当前会话、窗口代次、稳定样本、空闲发送状态及原Retry时序保留。
- 上述普通/恢复分界已逐函数查看 `AiReplyObservationRuntime.kt` 的具体条件。实际批次仍须在调用处用已有权威 `MomoWindowPageFingerprint`/window generation 与动作层实时校验，不增加授权中心。`AndroidRecoveryExecutionGate`类型/真正恢复消费者和 READY 正负测试保持；不把缺Activity作为普遍放行条件。
- **B-49 引用及模块合同**：`OcrPluginInstaller.downloadLatestPluginApk()` (`app/src/main/java/com/freedom/ocr/OcrPluginInstaller.kt:137`) 只转发 `downloadPluginApk(DEFAULT_PLUGIN_PACKAGE)`，常量定义位于`:349`；对全仓 app、business、资源、Gradle、测试、外部接口可见搜索无调用。`MainActivity.kt:1545` 当前实际按清单项 `packageName` 调用 `downloadPluginApk`，应用由`:app`作为application构建，非已发布library/SDK。P5可方法级删除旧无参包装和仅其使用的默认包常量；保留目录选择、HTTPS/哈希/包/version/signer验证、系统安装用户确认及FileProvider边界。当前未修改或删除。
- 检索证据：`rg -n -E 'downloadLatestPluginApk|DEFAULT_PLUGIN_PACKAGE|downloadPluginApk\\(' app/src/main/java app/src/test ocr-plugin* -g '*.kt' -g '*.xml' -g '*.gradle*' -g '*.kts'`；实际caller为 `MainActivity.kt:1545`。B36的旧AIDL binder在`OcrPluginService.onBind`对legacy action仍真注册，继续KEEP/BLOCKED，不能据B49移除。
- B01当前实际调用集合与上述位置在B9候选索引逐条对照；其中混合函数要按条件分支拆分职责，矩阵全局裁决仍未最终签署。无生产代码变更；P0/B9尚未退出。

### P0/B9 接续增量：B23 接口名/结果回执与 B24 取消语义（2026-12-06）

- **B-23 实际端口裁决**：执行计划旧名必须按本树真实API落位：`ChatMessagePort` 在 `ports/ChatPagePort.kt` (`:9`)；结构异步默认方法会回退到 `readRecentMessagesAsync`，而 `ChatMessageReadCoordinator.kt:301` 依赖该方法结构阶段不得启动OCR。生产 `MomoSocialAdapter.kt:9115` 有结构专用override；另有携带`isRequestCurrent`与`confirmedBaselineObservationId`的完整发送确认override (`:9148–9165`)，调用点在 coordinator `:351–352`。业务默认必须删除或缩窄前，需证明所有实现显式具备结构阶段与失效predicate，并把当前会通过 `super<ChatMessagePort>.readRecentMessagesStructureAsync` 回退的runtime fixture迁成等效独立结构读；发送proof仍必须接受新鲜有效predicate和正确baseline ID。正例/负例包含Momo自身结构首读不OCR、OCR过期结果不消费、later segment复用confirmed ID、发送证据baseline缺失走独立识别。
- 两参数 `sendDraft` 实际是同一 `ChatDraftInputPort.kt:64` 文件内独立 `ChatDraftSendPort` 的旧兼容方法，`ChatDraftInputPort` (`:58–61`) 仅负责输入`writeDraft/verifyDraft`，绝不得删除/改名。AI协调器 `AiReplyDraftCoordinator.kt:1921` 真实调用三参数终态callback；生产 `MomoSocialAdapter.kt:7513–7520` 和 `MomoDraftTransactionController.kt:90–99` 两参数方法只是空callback转发；各有大量测试fake只实现两参数方法，另有新测试双重实现。可在P2/P5把fake迁到三参数，并核所有 callback 正负证据后方法级删除两参数转发；保留实时draft重验、任务/联系人绑定、平台受理不等于发送确认及unknown不可重放。
- 精确代码caller索引由 `git grep -n -w -E 'readRecentMessagesStructureAsync|readRecentMessagesForSendConfirmationAsync|sendDraft' HEAD -- 'business/src/**/*.kt' 'app/src/main/**/*.kt'` 与全量 `/tmp/hta-p0-reverse-symbol-index.jsonl.gz` 交叉核对。未把文件名/旧文档误写的`ChatDraftInputPort.sendDraft`当作真实符号。
- **B-24现行撤销证据**：`MomoInterceptionRecoveryPolicy.admissionStatus` (`app/.../MomoInterceptionRecoveryPolicy.kt:20–27`) 仅当 `GestureExecutionStatus.CANCELLED` 且原因完整匹配 `accessibility_window_or_activity_transition;(queued_command_invalidated;)?submittedPageGeneration=...;currentPageGeneration=...` 时投影为`DEFERRED`；这是已被证明派发前的精确队列撤销。Android/已入平台的普通取消仍 `CANCELLED→ActionDispatchFact.UNKNOWN`；`gesture/gesture-api/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureTypes.kt:16–20`定义清楚。唯一生产消费 `MomoSocialAdapter.kt:7469–7472` 把此投影只用于私人拦截事务重试；另一个相册controller结果仅确认目标permit，不消费该policy。既有测试 `MomoPrivateFollowUpRecoveryTest.kt:243–278,1165+`覆盖前置过渡可重试、普通/平台取消保持取消与状态回调。P4可把执行层“确定未派发”的结果事实显式传递给该唯一业务消费者并退役reason regex；UNKNOWN、已派发前缀、真实取消继续不重放；不能把所有`CANCELLED`统一重标DEFERRED。
- 以上为P0证据/处置目的地；本轮未做P2/P4源码迁移。B9未退出。

### P0/B9 接续增量：B40 被动高亮链与检查点 CI（2026-12-06）

- `d411b462747ed83d86c784213e0434bc71a8d6a9` 对应 Freedom CI `47662466620` SUCCESS：架构/动作边界/资源、六个测试任务与业务及Gesture Core执行结果门禁、Freedom/OCR debug APK与适用签名检查通过；CodeQL条件跳过。本SHA仅含HTA检查点。
- **B-40方法级退役边界**：`OverlayPort.showNodeLayoutBounds/showPersistentNodeLayoutBounds` 当前仅声明为接口默认false (`core/.../OverlayPort.kt:25–35`) 并被 `AndroidOverlayPort` 两个override (`app/.../AndroidOverlayPort.kt:55–73`) 转到 `NodeBoundsHighlightOverlay.showAll/showAllPersistent` (`:77–86`)；`showAll`和`showAllPersistent`又唯独调用私有`showAllInternal` (`:113+`)。生产/测试源码中没有对两个端口方法的真实consumer。P5可在重查零caller及fixture后同批删除这组旧方法和只被它们使用的pass-through状态/画法；保留 `OverlayPort.showInteractiveNodeLayoutBounds`、`NodeBoundsHighlightOverlay.showInteractiveAll`、单节点highlight、窗口绑定快照、NodeHierarchyOverlay和手动布局JSON导出。`AndroidOverlayPort`本身、`NodeBoundsHighlightOverlay.kt`整文件不删除。设备侧浮窗依权限与真实人工验收仍NOT_RUN。
- 反查：`rg -n -w 'showNodeLayoutBounds|showPersistentNodeLayoutBounds' app/src/main business/src/main core/src/main -g '*.kt'` 命中仅interface/override；继续反查test/doc/反射及实际菜单才可最终标REMOVED。本轮无代码删除，状态仍待P5实退役验收。

### P0/B9 接续增量：B39 inspector/index 重叠对象反查（2026-12-06）

- **B-39保留独立语义，暂不合并容器**：`NodeTreeIndex` (`core/.../query/NodeTreeIndex.kt`) 为同一完整快照上的生产节点定位索引，提供 `NodePath`、结构身份、目标新鲜性、树diff、候选定位及窗口代次；实际调用涵盖 `NodeTargetResolver`、`NodeLocatorCandidateBuilder`、`MomoSocialAdapter`、`MomoSayHiAccessibilityInspector`、消息样本store等业务/查询链。`AccessibilityNodeInspectionIndex` (`.../query/AccessibilityNodeInspectionIndex.kt`) 由两个人工布局视图消费，用窗口内 visible+bounded spatial list 做交互命中。`AccessibilityHierarchyTree` (`.../inspector/AccessibilityHierarchyTree.kt`) 管理用户展开/隐藏/retainedPath并按深度优先展示层级行；不是查询索引。`NodeBoundsHitTester` 为纯几何多窗口重叠策略（windowOrder/windowId tie-break），而单页 `AccessibilityNodeInspectionIndex.nodeAt` 按面积/深度/drawingOrder；规则不同不可把“重叠命名”视作重复。`NodeInspectorOperations` 按选中窗口执行parent、同bounds隐藏和可见条目投影，归属交互UI。
- 架构回归 `tools/architecture/test_page_observation.py` L257–311、537+明确保护 live snapshot/层级/搜索/代码生成/parent-hide/窗口选择/UI两面和 hit testing；`test_observability.py:309`保护 NodeTreeIndex 的唯一实际读取/目标解析链。P5仅对完全相同的逐节点谓词/短路逻辑做小型REUSE抽取并维持双UI状态、单窗/多窗tie-break、可见隐藏/路径能力；当前没有证明容器整体可删的等效替代，结论KEEP各自容器，不合并扫描或UI树。
- 搜索：`rg -n 'AccessibilityNodeInspectionIndex|NodeTreeIndex|AccessibilityHierarchyTree|NodeBoundsHitTester|NodeInspectorOperations|InspectorSearch' app/src/main core/src/main app/src/test tools/architecture -g '*.kt' -g '*.py'`；源码及测试按实际生产consumer分离读取。无源码改动。

### P0/B9 接续增量：B12资料滑动许可、B32恢复双样本（2026-12-06）

- **B-12**：`MomoSayHiProfileScrollPolicy.permitsIdentityProfileScroll` (`app/.../MomoSayHiProfileScrollPolicy.kt:37–45`) 唯一生产consumer为 `MomoGesturePageReadinessInspector.kt:170`，还要求运行中的AI_REPLY身份采集、活动window id精确等于交易保存window id；它不授予其它资料动作，真实viewport/安全区域仍由同文件的`resolveIdentityViewport`/`restrictIdentitySwipeSpace`提供。`permitsPendingProfileScroll`及仅供该旧方式的`PROFILE_SURFACE_IDS/matchesProfileSurface`在production无consumer，只有`MomoReceivedGreetingsProtectionTest.kt:4047–4072`正负用例。P3在迁移该过时fixture到当前精确交易许可/活动窗口及安全viewport契约后可方法级移除旧pending permit和仅旧permit的五锚点谓词；保留`permitsIdentityProfileScroll`、viewport完整扫描、边界裁剪、位移目标和NOT_DISPATCHED有限重试。资料页返回链中的`MomoCompletionBackRetryGate`、`submitVerifiedProfileBackNavigation`是独立的真实结果/窗口回执链，不受该方法清理影响。
- **B-11冲突保持独立**：同一个资料返回组件仅在`dialog.h`已由新鲜源检查确证存在、同window复验且合法task/lease有效时使用原`performVerifiedNavigationBack`；这与当前规范的系统BACK限制形成计划已标记X02冲突。主线程若没有已核实可点击关闭控件，应保持BLOCKED；不得把`dialog.h`或所有资料页扩成BACK白名单。历史正例 `MomoSocialAdapter.kt:4904–4914` 不是新授权，也不得伪造新关闭目标。
- **B-32**：`RecoveryContext.observeTarget(routeId,fingerprintKey)` 是统一恢复事务目标/route、检查点与验证身份的双样本事实 (`business/.../recovery/RecoveryContext.kt:149–167`)；`pageRecoveryVerificationGate.observe(gate,key)`在caller作用域做route-specific页面稳定确认/重置。混合路径 `AiReplyObservationRuntime.handlePrivateStartupDetailOwnership` 只有`pendingListRecovery`才并行调用RecoveryContext，普通/手动详情仅需local gate；两个身份/状态用途并不等同。真正的Unified Recovery list/greetings route (`AiReplyObservationRuntime.kt:9233`及`:2670`等) 对原checkpoint、task/route/run与局部结构样本分别核对；`BusinessRecoveryProtectionTest.kt:568–778`验证两次样本以及route/fingerprint/恢复状态重置。P1仅可在同一观察/恢复事实经逐时序证明由一个现有owner原子完成时删除完全重复的一次观察；保留route、run、checkpoint及另一目标独立样本，普通访问不得套恢复双样本。当前证据不足以删除任何一层，结论KEEP并持续核对P1接线。

### P0/B9 接续增量：B18–20、B33–35、B46 生产接线复核（2026-12-06）

- **B18/B19**：`AccountBrowsePopupExecutor`只选择critical/wait/no-target/max/system dismiss/已观察bounds点击决策，不持有计数或准入；`AndroidAccountBrowseWorkflow`的`handleMomoPopup`仅在新鲜、非敏感popup与原任务仍有效时执行`NodeAction.DISMISS`或共享gesture click。`ACTION_DISMISS`仅`performed=true`后加一次尝试并等待重新扫描；协调器返回`ActionDispatchFact.NOT_DISPATCHED`的坐标点击保留原计数。维护两种事实来源：无dispatch/已提交/未知，不能把`ActionResult.performed`当平台成功或业务关闭。B18须保留敏感内容、未知不执行和真实关闭后重新扫描，必要的安全局部豁免需具体目标证据；不得改为无条件gesture/通用dialog豁免。B19迁移后仅已知`NOT_DISPATCHED`不消耗执行尝试，`UNKNOWN`不重放，原上限/时间窗口和实际关闭验证继续由workflow持有。
- **B20**：`AccountBrowseRecoveryExecutor.isRetainedObstructionEvidence(reason)` (`app/.../AccountBrowseRecoveryExecutor.kt:7–14`) 被workflow多处消费，包括`checkFeedListReturned`、详情/动态tab稳定和滑动后遮挡分支；生产输入来自`MomoSocialAdapter.inspectPage`合成reason，包含页面身份保留/真实Dialog window等遮挡说明。reason string现在同时承载排障展示与业务分支，不应简单删成无阻挡判断。P4以现有 `BrowsePageEvidence` 内实际结构化 blocker/window/fingerprint fact迁移所有workflow使用，再退役其reason子串分类；保持临时遮挡暂停并保留原feed任务、未知遮挡不开放写权。文案展示仍保留，文案改动不能改变行为。
- **B33/B35**：`AccountBrowseRuntime.observeFeedReturn`是`FeedReturnVerificationPolicy.decide`唯一当前生产调用，始终`rootAvailable=true` (`business/.../AccountBrowseRuntime.kt:764–769`)。真正root不可读时`AndroidAccountBrowseWorkflow.checkFeedListReturned`在`:3607–3620`先重置返回样本、只读等待，不调用policy；所以policy的false-root分支当前不可达但其正负测试仍存在 (`BrowseGoldenClosureTest.kt:3076–3080,4107–4109`)。可在P4将未知/未读root保持在workflow前置wait并移除policy中不可达入参/枚举，测试改测这个实际owner；必须保持缺root等待、不是刷新/失败/已返回。`SocialBrowsePort.inspectFeedReturn/FeedReturnEvidence`仅声明于`SocialBrowsePort.kt:257`并在`MomoSocialAdapter.kt:1508`覆写，没有caller；真实替代是`inspectFeed` + `captureVisibleFeedSnapshot` + `scrollExecutor.isFeedPositionRestored` + `AccountBrowseRuntime.observeFeedReturn`，workflow同时保留原始列表指纹、稳定样本、真实位置确认。P4可连同B33移除旧接口/DTO和只供其服务的override；不能降为只到列表或`RESTORED`即未核对计数/位置。
- **B46**：普通`MomoPopupInspector.inspect` -> 私有`inspectWithDeadline`，由`MomoSocialAdapter.inspectPage/inspectPopup/inspectExternalPopup`消费，用于普通候选、显式关闭提示和dialog内联卡归属；严格`inspectBlockingOverlay`在`MomoGesturePageReadinessInspector`和MomoSocialAdapter两个新鲜root路径(`:4355`,`:4803`)再次检查整棵树、弹窗候选/敏感提示/关闭目标及预算完整性，服务严格写操作readiness。两路径共同遍历几何、可见性、class、ID、文本和预算，但意图/输出故意不同；普通`inspect`结果不授权写。P4可共用低层deadline遍历/节点字段事实，保留两套评分、窗口、敏感遮挡和截断输出；完整树不完整时仍fail-closed，不用普通探测结果放行。当前没有证明整条扫描完全重复，不能删`inspectBlockingOverlay`或降级其动作门禁。
- 上述条目未变更代码。实际行号与类型以fixed source tree `30616947...`之后确认无生产源码变更的HEAD为准；方法只可在对应P2/P4迁移和正负测试同批退役。

### P0/B9 接续增量：B26 恢复路由谓词来源边界（2026-12-06）

- `ReceivedGreetingsRecoveryRouteAdapter.matches` (`business/src/main/kotlin/com/freedom/features/aireply/ReceivedGreetingsRecoveryRouteAdapter.kt:14–15`) 本身只要求 `adapterFingerprint` 非空；不能单独当作招呼列表识别器或冷启动许可。实际唯一生产匹配入口在 `AiReplyObservationRuntime.kt:1879`，并先限定包名及允许任务集合 `{AI_REPLY_PRIVATE_MESSAGES, AI_REPLY_RECEIVED_GREETINGS}`。其收到招呼指纹生产者由 `MomoSocialAdapter.receivedGreetingsRecoveryFingerprint()` 返回，先以当前目标包、真实有效 window ID、`isWindowCurrent`、`hasReceivedGreetingsListFingerprint` 确认，再调用 `MomoWindowPageFingerprint.windowIdentity(..., pageKind="RECEIVED_GREETINGS_LIST")`；返回前会再次检查窗口代次。route registry本身也要求adapter task与调用方 `allowedTaskIds` 相交，动态Feed、外包名、错误任务负例已在 `BusinessRecoveryProtectionTest.UnifiedRecoveryRouteRegistrationTest` 的 `messagesDynamicFeedAndGreetingsRoutesStayModeScopedOnSameMainActivity`（约1332–1371）及 `PrivateMessagesGoldenClosureTest` 的模式路由用例（约209–242）覆盖。
- 因而本项不是可以仅凭宽 matcher删除的冷启动旁路；保留当前单一route adapter和权威窗口/结构生产边界。后续若调整，须继续由既有producer给出确证身份，并保留允许任务、包名、注册状态以及错任务/错窗/冷启动拒绝的正负验证；不得在adapter内复制页面扫描或改变RecoveryContext授权。

### P0/B9 接续增量：B27 相册选择旧/新局部证据反查（2026-12-06）

- `MomoImageEntryPolicy.resolve` (`app/src/main/java/com/freedom/adapters/social/momo/MomoImageEntryPolicy.kt:14–15`) 当前仅有测试调用；生产 `MomoChatPageInspector.kt:617` 消费 `resolveOwned`。旧版本额外要求父布局ID，新方法仍精确约束唯一候选、包名/控件ID/class、可见可用可点击和有效边界；P4可在迁移测试保留单候选及所有拒绝断言后移除旧resolver，不删测试。
- `MomoAlbumSelectorInspector.resolve` 仅由 `MomoPrivateFollowUpRecoveryTest` 纯策略用例调用；生产 `MomoSocialAdapter.kt:6819,7248,7291` 消费 `inspect(root, targetPackage)`，其对临时借用节点确保释放，并核查包名、唯一title、祖先可点击选择器及包含关系。测试迁移需保留重复title/箭头、错层级、不可用/空矩形的负例；若当前节点检查无法与策略用例逐项等价，应标注保留独立合同，不为零引用强行删除。
- `MomoAlbumDirectoryInspector.isConfirmed` 仍由生产 `MomoImageSendTransactionController.kt:156` 消费；`isNewDirectoryWindow` 及 `resolveFreedomName` 仍由MomoSocialAdapter当前选择链消费（`:6901–6927,7304`），不是旧路径。旧 `resolveFreedom` 当前只有测试调用，但其严格完整directory/list/row/name/count结构及正数count，比宽松的 `resolveFreedomName` 确认更强；迁移前须逐项保留夹具和对应语义，不能把名称查找到当作目录准入。
- `MomoFreedomAlbumInspector.inspect` 与聚合 `selectionCount` 在生产无调用，仅被 `MomoIdentityProfileRecoveryTest` 测试调用；生产发送/选择路径直接使用 `ownedSelectionTarget`、`ownedUnselectedTarget`、`ownedSendTarget` (`MomoSocialAdapter.kt:6946–6968,7294–7299`; `MomoImageSendTransactionController.kt:160,240–242,261`)。聚合inspect的截断、完整候选集、唯一选择数与整网格可见证据需由测试迁移到当前各精确owned target/计数合同；旧统计值本身不得授权任意后续点击。可能的P4处置为逐方法 `RETIRE_UNUSED`，只在测试保护等价性同批迁移后成立；不删测试源文件，不删现行owned target方法及其唯一安全职责。
- 本复核是调用/职责取证，不是删除授权或等效测试结果；所有列表引用由当前 `rg` 结果确认。无生产代码改变。

### P0/B9 接续增量：B37、B48、B50、B51 反向合同边界（2026-12-06）

- **B37**：`TaskPolicy` 注册器本身有真实生产消费者：`AiReplyDraftCoordinator.kt:511,549` 解析task policy，`AppCompositionRoot.kt:1015–1070` 从同一注册器取得私聊/招呼的 `contextPolicy`，模型请求读取 `contextPolicy` 与 `modelContract` (`AiReplyDraftCoordinator.kt:521,553,1079`)。相反，`evaluateTrigger`、`perceptionConfig`、`recoveryDirective` 只有实现/默认实现与 `BusinessMessageSessionProtectionTest` 合同测试，当前生产无调用；不得因此删除整个接口/注册器/context/model合同。P5仅在将三组测试的有效语义迁移到实际运行中的准入、消息读取及恢复authoritative owner并保留原负例之后，才可方法级退役纯测试面；目前保留而非“零引用删除”，也不能把声明层ELIGIBLE引入生产准入。
- **B48**：生产OCR worker仅消费 `MomoOcrVisualSymbolGuard.reconcileWithTokens` (`MomoChatMessageOcrProcessor.kt:829`)；`reconcile`字符串投影仅在 `OcrProtectionTest` 旧/兼容投影测试使用，`MomoOcrTextSelector.selectPrimary` 仅见定义与同测试文件的纯策略用例，产品代码没有引用。删除必须先把旧投影正负断言迁到typed返回字段/现行OCR选择宿主，禁止丢掉乱码、未知token、符号/emoji渲染的有效断言；`MomoOcrTextSelector`整文件删除仍须按P5授权边界单独审理，不能因为方法无生产调用就删文件。typed算法、OCR置信度和模型合同保持。
- **B50**：均有真实升级/兼容消费：`LegacyRunModeMigration.removeObsoleteSelection`由`MonitorStoreRepository`初始化调用；`TaskLaunchParametersStore`是实际repository序列化实现；`EncryptedAiModelConfigurationRepository`仍读取旧provider/baseURL codec；个性化设置读取由`AiReplyPersonalizationStore`承接。文件名含legacy/旧值不是可退役理由，依P5 KEEP并保留旧配置升级、用户设置、当前默认及加密行为，不碰迁移兼容。
- **B51**：六个候选drawable实际存在于 `app/src/main/res/drawable/ic_floating_{capture,clear,close,hierarchy,logs,more}.xml`。生产UI/menu无这些具体资源的运行时引用，但治理保护明确引用文件身份：`tools/architecture/test_observability.py:831`、`test_lifecycle_recovery.py:1265–1276` 对这些菜单资源不再被使用有架构负例，`pp_r00_freeze.json` 仍登记资源冻结身份；当前浮窗菜单使用 `ic_floating_visualizer/export/launcher`。通用 `getIdentifier` 唯一命中为系统 `alertTitle` (`FreedomUi.kt:65`)。因此引用表中应区分无生产consumer与有治理/冻结合同，不可按生产rg零命中判无用途。P5条目明确要求整资源文件另授权删除且须重查manifest/XML/theme/打包/动态名称；当前 `KEEP/BLOCKED`，六个资源一项也不删，阻塞仅限该删除范围，其余P5继续。

### P0/B9 接续增量：B38 查询谓词与解释器职责边界（2026-12-06）

- `NodeSelector.matches` (`core/src/main/kotlin/com/freedom/core/accessibility/query/NodeSelector.kt:59–99`) 为执行查询的AND短路布尔谓词；`criteria()` (`:142–236`) 为诊断解释器构造按字段逐项计数的criteria，同一captured-field、值匹配、组合anyOf/noneOf条件在源中双写。生产 `NodeTreeIndex.findAll/findUnique` 调 `selector.matches` (`NodeTreeIndex.kt` query loop)，`NodeSelectorExplainer.explain` 遍历 `criteria()` (`NodeSelectorExplainer.kt` candidate loop)统计每项命中、累计及near-miss。它们输出契约不同：不能用criteria全量逐项计算替代短路查询，也不能删诊断统计以省重复。
- 已有 `NodeQueryProtectionTest` 对真实captured-field失败、fields、组合条件及 `NodeSelectorExplainerTest` 的诊断steps/near-miss/budget有断言（约370–560行、NodeTreeIndex区955行起）。P5仅可在不引入新匹配中心的前提下复用单字段谓词，保留执行器短路和解释器逐项输出；需保留field、anyOf、noneOf、截断/预算正负断言，并验证匹配等价及性能。当前仅确认候选，禁止改算法或直接删任一完整职责。

### P0/B9 接续增量：B25/B28 调用顺序与发送证据保护（2026-12-06）

- **B25**：`MomoDraftTransactionController.sendDraft`两参版本转入三参结果回调版本；`AiReplyDraftCoordinator.kt:1921`在生产只调用带terminal gesture callback的现行入口，`MomoSocialAdapter.kt:7513–7520`把两参无回调入口薄委托到三参。controller发送链要求当前任务/绑定lease、当前conversation与同窗标题、composer text、唯一send control，捕获task/window上下文，并在队列执行前后由`targetStillCurrent`重复检查owner、lease、会话title及唯一按钮。`isCurrentDraftTarget`首次核验与后续包名/activity/window/标题重查不是可直接合并的纯同一快照；尤其延迟到平台前复核是防止焦点变更、用户编辑或切换联系人的安全合同。P2可移除明确无生产consumer的两参包装/测试调用，但保留可证明不同时间点的重读/平台前校验；不得因“同方法名”删竞态防护。
- **B28**：`MomoImageSendEvidenceInspector.newImage`要求baseline与transaction/window/conversation/lease一致；其上游再要求真实目标包、有效window ID、非空Activity、唯一标题、composer/emotes、精确消息列表及原count (`confirmedMessageList`, `:281–305`)；随后根据原始append边界、row index、方向、唯一图片行、sender/status控件和真实状态识别确认。计划要迁移的是 `snapshot.window.activityClass == baseline.originalWindow.activityClass` (`:135–137`) 这一额外同Activity业务门禁，不能把目标换成不同window、旧generation或跨lease。测试 `MomoPrivateFollowUpRecoveryTest.kt:675–681` 当前明确拒绝活动名改变；P4须把该断言迁为缺Activity仍可在同精确window/transaction下确认的正例，并保留错window、错代次、错baseline、重复/歧义图片/未终态等全部负例。现状的拒绝结论只记录当前合同，不可冒充迁移已验。

### P0/B9 接续增量：B30/B31 退避与安全重试原因来源（2026-12-06）

- **B30**：`MomoSayHiListSnapshotRecoveryPolicy.retryDelayRangesMs`仅是六个单值退避点 `500/1000/2000/5000/10000/30000ms`，其 `onSnapshotIncomplete(windowKey)` 自有按窗口隔离的attempt计数、无限只读重试封顶和测试可注入 `sampleDelayMs`。相同只读退避值唯一共享权威为 `RecoveryScheduler.readOnlyRetryDelayMs` (`business/.../RecoveryScheduler.kt:256–259`)，大量AI/恢复调用及三个合同测试实际使用它；`MomoSayHiListSnapshotRecoveryPolicyTest`也已比较共享值。P4可移除重复的默认数字表并调用公共纯函数，保留测试注入/attempt/window/reset与settle和手势互斥状态，不把scheduler变成此类异步状态的owner。
- **B31**：生产仅在 `MomoSocialAdapter.kt:3503–3506` 安全目标二次校验失败分支拼接 `SAYHI_SAFE_TARGET_VALIDATION_FAILURE_REASON_PREFIX`（`:9519–9520`），并传 `failureEvidenceHash`；`MomoSayHiTraversalState.deferRow` (`:435–469`) 用 `startsWith` 识别安全失败，影响单行安全目标失败预算、证据hash持久化和耗尽后的只读等待。reason同时被checkpoint保存/日志展示，不能整体删除reason；P4应由现有validator以typed结果携带安全失败类别/主体failure reason，并让状态owner只按该typed分量计安全预算，继续保存可读reason、hash、三次上限、证据变化双样本重启及其他临时失败处理。所有 `safeTargetFailureReasonPrefix` fixture调用需要迁移，不删原安全预算测试；现状无源码迁移或门禁变化。

### P0/B9 接续增量：B47 普通UI过滤与正文分类的双合同（2026-12-06）

- `MomoChatUiTextFilter.isNonMessageUiText` (`app/.../MomoChatUiTextFilter.kt:10–14`) 使用归一化后exact set，含“通过敲敲向你打招呼”；`MomoChatMessageTextEvidencePolicy.isNonMessageUiText` (`:213–220`) 同类归一化但词表不同，采用equals/startsWith/contains宽匹配。生产reader `MomoChatMessageReader.kt:811` 对非已确认正文才将两者OR合并拒绝，正式 `bodyOwnershipConfirmed` 文本保留；Reader另在`613/629`按正式正文/结构调用精确description/structural规则，不应误把宽匹配用于已确认正文。通用domain parser `ChatMessageParser` 的时间、元数据和系统文案过滤也不等价，且受bodyOwnershipConfirmed条件保护。
- P2只可共用归一化实现、按明确调用点保留exact与宽匹配及各自词表，迁移后逐项保留“关注/图片/发送”孤立控件正例过滤，正式正文包含这些词不误删，敲敲/系统通知不送模型、OCR未确认文本/UNKNOWN slot仍不伪造等现有断言。测试 `MomoIdentityProfileRecoveryTest` 中UI exact predicate，`MomoPrivateFollowUpRecoveryTest`、message reader/黄金闭环保护均需回读。当前不删入口、不将contains规则扩展到正式正文。

### P0/B9 接续增量：B36 OCR兼容Binder的当前生产合同（2026-12-06）

- `app/src/main/java/com/freedom/ocr/PluginManager.kt:41–105` 仍以旧 `IOcrPluginService` 接口通过显式component及 `com.freedom.ocr.action.BIND_OCR_PLUGIN` 绑定独立插件；`ocr-plugin/.../OcrPluginService.kt:140–220` 为旧AIDL实现 `legacyBinder`，`onBind` 仅AutoJS专用 `ACTION_OCR` 请求返回另一个binder，否则返回legacy binder。manifest实际导出服务并受 signature `BIND_OCR_PLUGIN` 权限限制 (`ocr-plugin/src/main/AndroidManifest.xml:25–35`)，两APK保持匹配的AIDL合同和架构冻结SHA；这是本仓当前真实生产caller，不能因名称“legacy”或外部SDK调用不明删除。
- P5结论目前为KEEP；若将来实现客户端迁移，仍需明确版本支持/原安装版本回连及主机/插件同步发布合同、保留签名权限、协议校验、资源回收与OEM bind正负证据，并依据正式升级授权再裁决。OCR算法、模型/FD/native预算不受B36任何清理影响。

### P0/B9 接续增量：B29 页面结构与媒体Activity指纹（2026-12-06）

- `MomoSayHiPageContract.classify` (`MomoSayHiProfile.kt:68–94`) 对GREETING_PROFILE_CARD仍要求观察到的 `NewSayHiCardActivity` 辅助提示及其精确 `rv_card_content`/`close_container` anchor；招呼主列表反而只在 `receivedGreetingsListFingerprintConfirmed` 后接受，与Activity无关。P3不能把旧活动名约束扩成所有资料卡业务准入，也不能仅看content/close控件绕过其它稳定列表、窗口和动作校验；若未捕获卡片布局需变更page identity合同，应列作需新结构证据的边界，不伪造fingerprint。
- `MomoDynamicDetailFingerprintPolicy.videoMatchedPath` (`MomoPageInspector.kt:1031` producer；`MomoDynamicDetailFingerprintPolicy.kt:166–175` policy) 除完整窗口扫描、无Momo首页冲突、全屏媒体与成对top tabs或top publish入口外，还要求精确 `FEED_VIDEO_VIEWER_ACTIVITY_CLASS`。该Activity条件当前是媒体页分支识别的一部分，不是普通写lease。P4若要移除它，会改变已知页面fingerprint；须证明仅结构事实足以唯一识别、旧错Activity/首页/不完整树负例仍拒绝，并不新增第三套page recognizer。当前按范围留为P4证据门槛；如必须改变既定平台/指纹合同则单列BLOCKED，不能在P0直接移除。

### P0/B9 接续增量：B13 收到招呼资料卡“列表”入口（2026-12-06）

- 生产序列 `MomoSocialAdapter.kt:2390,2506` 先取一次结构目标，再新鲜双采样；`inspectSayHiCardListTapTarget` (`:2495–2520`) 负责目标包/精确CARD_ACTIVITY、同window/windowId、window-current和屏幕指标。`MomoSayHiCardListTapPolicy.evaluate` (`MomoSayHiCardListTapPolicy.kt:23–82`) 再检查同一快照唯一visible `close_container`、可点击有效矩形、页面上方区域和唯一精确“列表”子标签；另由`hasStableTargetPosition`对两份新树的window/time/路径/矩形确认。gesture前又重验窗口/快照年龄、captureContext与`markCardListTapSubmitted`。因此局部`evaluate`的CARD_ACTIVITY判定可在P2与适配器唯一页面身份owner等效后移除，但必须将错Activity测试迁到实际target inspector；不能删除唯一“列表”安全目标、完整树、双样本位置、window current或派发前新鲜复核。`MomoSayHiTapReadinessPolicy`用于不同的招呼头像/整行点击目标几何，不是此卡片入口的重复实现，保留。

### P0/B9 接续增量：B42 样本封存与崩溃恢复共享底层边界（2026-12-06）

- 唯一正常生产封存链为 `MomoChatSampleArchiveDataStore.packageVerifiedArchive` (`app/.../MomoChatSampleArchiveDataStore.kt:73–78`) → `MomoChatSampleArchivePackager.packageVerifiedArchive`，为已结束采集目录写manifest、验证目录、检查空间、直接打包最终ZIP、验证并在失败时删除临时目标。启动时恢复链由同store的 `recoverPendingRuns` (`:83–91`) → `SessionSampleArchiveRecovery.recoverPendingRuns/sealInterruptedDirectory`；用进程token owner marker区别活动采集，补写PROCESS_INTERRUPTED证据、同步run日志、再写manifest，ZIP写到recovery临时文件、验证后备份旧目标、原子替换/复验、失败回滚；仅验证成功后清源目录及marker。`SessionSampleArchiveIntegrity`是两个方向共用的真实manifest/SHA/path-safe verifier。
- 两个封存函数有重复的 `ZipOutputStream` 逐文件walk/copy；交易包装、final name与失败删除、恢复metadata、backup/atomic move/rollback/source cleanup不是同一生命周期，绝不能合并成一个业务流程或共享状态机。P5可考虑提取极小无状态底层ZIP writer，所有不同temp/final路径与状态步骤仍由既有owner控制；如无法保证源文件快照/路径安全/写入失败后原目录完整无损，则KEEP重复片段更安全。测试 `RunDiagnosticsStabilityTest.kt:4653–4869`覆盖manifest tamper、恢复、重复启动、活动owner、不清源、崩溃点、回滚和实际ZIP回读，迁移不删这些保护。

### P0/B9 接续增量：B02/B03 普通搜索与已绑定会话证据边界（2026-12-06）

- `AiReplyPageEvidence.chatLocatorWindow` 要求 `messageListTarget` 与 `inputFieldTarget` 同 package/windowId/generation (`AiReplyPageEvidence.kt:101–105`)，`collectChatWindowEvidence/windowSessionKey/chatSurfaceKey` 随之依赖消息列表与输入框目标及conversation identity (`:108–166`)。反向生产调用不是普通搜索专用：`AiReplyObservationRuntime.kt` 多处绑定、消息窗口回执、OCR/历史检索、回复/发送、拒绝及恢复检查都消费window/session或surface key（实际行点包括 `1223,1252–1291,1713,2152,2438,4123–4124,4327–4343,5695–5836,6130–6131,6311,6554–6574,6732–6766,6840–6847,11038–11143`）；`PrivateMessagesTraversalTaskExecutor.kt:201–209,664–676`也把surface key作为当前会话一致性指纹。不可删除或全局放宽共用键，否则会冲掉绑定/回执/身份边界。
- B02最终目的地限定为P2中普通搜索/观察阶段对composer/titling完整证据的额外业务阻断；应以父访问归属、当前消息列表实际window及局部搜索读取授权开展安全观察，且不得建立可发送/可绑定windowSessionKey。确认联系人/标题、现行窗口代次、OCR批次、草稿及发送仍消费严格完整绑定。具体所有搜索入口和旧局部拒绝条件需在P2逐调用迁移，当前保留共用identity/key实现。
- B03 `inspectGreetingChatAdmission` 先检查Run/task/lease/recovery、已绑定source row hash和verified platform ID、规范标题、共享window evidence (`AiReplyObservationRuntime.kt:1077–1129`)，`greetingBindingRejectReason`再要求同一不可变binding对象、visit/run generation并重做当前页面/窗口/租约观测 (`:1134–1155`)；它实际供OCR/回复/发送异步回调多处消费，不是重复启动主业务准入。迁移时仅避免把普通导航/搜索锁在发送绑定门禁内；已建立招呼binding后所有回调继续校验同一联系人/行/window/visit/run，未确认ID或错窗不得计数、导入模型或发送。无源码变更。

- 本地/远端 PP-DEV 均为 `8690ca07dda88a7a3f69a9729946d00467161db7`，工作区仅有本检查点增量；该 SHA 的 Freedom CI `47665173202` 已 SUCCESS（CodeQL/发布条件性跳过）。下方 B21/B10 仅为只读调用链裁决，无源码施工。

- P0检查点提交 `4a3bca225c672b3f1f83b5ea6416ebcb9041e5b2` 的 Freedom CI `47665713764` SUCCESS：架构/动作安全/资源门禁、完整Gradle测试与结果检查、OCR及Freedom debug APK构建和适用签名检查均成功；CodeQL及APK发布条件性SKIPPED。该CI只验证提交`4a3bca22`，不证明本次未提交的后续审计记录之外的HTA行为或真机。

### P0/B9 接续增量：B21 观察已进入私聊页的身份来源窗（2026-12-06）

- `ObservedPrivateChatIdentityTarget.sourceWindow()` (`ChatSessionManagementPort.kt:70–85`) 当前要求同代次 `messageListTarget.window == inputFieldTarget.window`，并要求CHAT_DETAIL、包名/visit/run、conversation identity、有效window key和完整树；现有实际生产建立/读取/搜索/异步return caller位于 `AiReplyObservationRuntime.kt:4171–4220,4327–4369,4450–4509,6713–6737,9837–9845`及 `PrivateMessagesTraversalTaskExecutor`。P2可移除身份采集阶段不需要的 `inputFieldTarget` 完整性前置，只用真实当前消息列表window和独立会话身份、当前任务run/visit；它不能产生发送绑定，仍需满足身份采集目标确为同一chat/detail且完整有效树。
- 严格 `windowSessionKey/chatSurfaceKey` 仍由后续正式绑定、OCR/历史窗口和发送回执大量消费（见B02），不能为修复ID观察而全局放宽。错window、冷启动无主租约、未选中visit、不同conversation/代次、测试中损坏或不完整树必须仍拒绝；真实ID只来自当前已选来源row的avatar/显式平台ID能力，并须保持不采集身份等值展示名作为ID。当前只是调用证明。

### P0/B9 接续增量：B10 共享资料访问与Nearby自治执行边界（2026-12-06）

- 当前production只有一个资料ID读取执行器 `MomoSocialAdapter.advanceIdentityProfileCapture` (`MomoSocialAdapter.kt:3978,4082+`)，由已选招呼或私聊访次传入各自stage guard、window/task身份和消息来源；它读取新鲜完整当前树、返回未验证/唯一平台ID或显式失败，从不复用先前树、viewport或ID。Nearby运行事务统一在业务层 `PersonalDynamicVisit`，适配器 `ProfileCapture.PersonalVisit`仅持有一个pending command slot和原task lease，并在 `plan`中委托其页面/动作决定 (`MomoSocialAdapterComponents.kt:240–295`; `NearbyBrowseRuntime.kt:115–...`)；Android `submitPersonalVisitAction`只向原gesture通道派发并返回 `ActionDispatchFact`，owner随后验证真实目的页/返回 (`MomoSocialAdapter.kt:698–735`及`:4712–4735`)。此为共享采集实现与自治执行层之间的明确生产接线，不是可新增新的profile engine。
- `PersonalVisit.owns` 仍要求原lease相等、当前 profile 未选中/动态页来自同visit；window变化只接受同package/id、原Activity非空且精确同Activity、generation前进并且还未处于PROFILE的有限过渡 (`MomoSocialAdapterComponents.kt:261–278`)。这些旧判断与一次Activity变化时是否同一visit需基于真实状态/child window回执，不能在P0概括删掉。P3按私聊/招呼“身份ID”与附近“只动态不采ID”业务分别保留；附近图片/视频未知动态数不伪造count，错误窗口/已停止/撤权与未知返回仍失败安全。

### P0/B9 接续增量：B34 事件来源诊断与触摸保护事实（2026-12-06）

- `AccountBrowseInteractionEventClassifier` 在 `business/.../AccountBrowseInteractionEventClassifier.kt:30–139` 消费现有 `event.inputOriginDecision` 的精确已派发actionId证据，但 `isProgrammaticInteractionEvent`也读 `programmaticActionLabel` 子串与时间窗口；`AccountBrowseInteractionEvidenceClassifier` 对自由文本 `lastGlobalTouchEventOrigin` 中“Freedom 自动滑动期间”判断是否为独立触摸，并用 `lastProgrammaticScrollLabel` 生成诊断。生产构造在`AndroidAccountBrowseWorkflow.kt:253–254`，事件、Activity转换及read-only观察链分处 `:3308,3455–3463`和classifier；测试集中在`BrowseGoldenClosureTest` 以及 `AndroidPageObservationProtectionTest.kt:100+`。
- `lastGlobalTouchEventOrigin` 虽名为来源但Android全局touch事件并未提供来源应用/坐标；workflow在gestureInFlight时置 `touchStarted/EndedDuringGesture` 并保留“自动手势期间触摸/中断候选”，否则触摸立刻暂停危险动作。替换为已有 `InputOriginClassifier` 的输出并不等价：后者的实际手势账本需action/time/geometry/window匹配，不可宣称可识别全球触摸来源。P4按typed action-kind/dispatch ledger和已有显式touchActive/touchStartedDuringGesture事实迁移控制流；未知来源只触发既有只读复核、不升级自主动作或SELF_INJECTED。日志文本继续作为显示信息，文案不能控行为。必须保留真实同期触摸保护、布局/启动滚动抑制窗口及UNKNOWN分类负例；当前未改。

### P0/B9 接续增量：B22 收件箱识别与稳定样本保留边界（2026-12-06）

- `stabilizeConfirmedChatList` (`business/.../AiReplyPageStability.kt:11–56`) 当前只由 `MomoPageObservationCoordinator.stabilizeIncomingPageSnapshot` (`:141`) 实际生产调用；它跨短暂UNKNOWN时不拷贝旧节点，只在包/activity/window generation、message-tab锚点路径、选中bubble和当前可见RecyclerView viewport仍相等时把新样本归类为CHAT_LIST。Activity相等是当前额外条件，P1/P2可针对同一真实窗口代次与完整当下结构/viewport证明迁移，不能降为只看Activity或复用旧坐标/节点路径；单测 `BusinessMessageSessionProtectionTest.AiReplyPageStabilityTest` 约1722–1784要求错Activity/窗/锚点/视口继续拒绝，迁移正负例需保持。
- `MomoInboxPageRecognizer` (`business/.../MomoInboxPageRecognizer.kt`) 是已读snapshot `pageKind` 到私聊流程本地四态枚举的简单只读投影，生产在 `AiReplyObservationRuntime.kt:385,2134,3067–3068,5563` 使用且无Android/抓取/租约能力；若P2要删，逐点直接消费现有 `ChatPageKind` 并保留UNKNOWN/错页分支、清理测试enum fixture，不能新增替代router。`MomoReceivedGreetingsPageRecognizer`则由runtime line402以现有Adapter `ReceivedGreetingsPageArrivalStatus` closure提供结构状态，保留read-only contract和异常转UNKNOWN，不能将人工页面状态判定迁成runtime自行扫描。二者不相互替代，也不自动授予主准入。


### P0/B9 OCR 支撑与插件注册增量核验（2026-12-06）

- `OcrPerformanceDiagnostics` / `OcrSlowCallObservation` (`ocr-plugin-api/.../OcrPerformanceDiagnostics.kt:4–80`) 是宿主 `OcrManager.kt:338–346,392,593`、插件 `OcrPluginService.kt:98–99,536–540`共享的观测格式/单次慢调用令牌；AIDL缺字段显示 `UNAVAILABLE`，series长度2048及样本数16/shape维度8有界，late callback与完成调用不会重复报慢。`app/src/test/.../OcrProtectionTest.kt:1557+`保护旧插件缺字段、非数字内容和上限。KEEP独立跨APK观测合同，不授予识别或重试准入。
- `OcrEngineRecoveryGuard` (`ocr-plugin/.../runtime/OcrEngineRecoveryGuard.kt:9–95`) 由 `OcrPluginService.kt:343–...`与`armEngineRecoveryWatchdog`链构造；`OcrPluginRuntimeProtectionTest.kt:247+`覆盖冷载入/推理预算、硬退出、释放失败一次性升级、完成后不再升级。它与推理deadline及native清理共同保障插件进程回收；KEEP，无HTA业务准入职责。
- `OcrPluginDiagnosticRelay` (`.../OcrPluginDiagnosticRelay.kt:15–113`) 由service、`OcrModelManager`、`OcrEngineHolder`、ORT engine通过同一`as Log`别名调用；request FD以nonblocking atomic frame写入、有界wire记录并确保journal/FD finally释放。没有日志请求则普通Android日志继续、管道失败只丢诊断，不阻塞OCR或watchdog。KEEP诊断传输与并发隔离，无重复业务存储中心。
- `OpenCVUtils.init` (`ocr-plugin/.../OpenCVUtils.kt:16–68`) 的唯一生产调用由`OcrEngineHolder.kt:12,72`初始化native engine时触发；官方`OpenCVLoader.initLocal`失败保留ABI/native library诊断并以原因为cause抛出。只做进程内一次性OpenCV加载，不参与识别结果/业务准入。KEEP原生依赖初始化与可诊断失败。
- `ocr-plugin/src/main/AndroidManifest.xml:12–36` 注册受`com.freedom.permission.BIND_OCR_PLUGIN`保护的exported wake Activity和OCR service；service同时声明AutoJS `org.autojs.plugin.PADDLE_OCR`及Freedom `com.freedom.ocr.action.BIND_OCR_PLUGIN`。结合宿主`PluginManager.kt:41–105,208+`的显式Freedom bind、`OcrPluginHost.kt:944+`对旧action的兼容说明及镜像AIDL检测(`verify_boundaries.py:541–556`)，属B-36真实外部合同，KEEP/BLOCKED独立移除，不能用宿主当前主要调用路径推断AutoJS旧action已退役。
- 本组覆盖5条之前标记PARTIAL的文件，全文读取并核对生产/测试/manifest或架构引用；不改变源码、不核销整个B-36或插件面其余PARTIAL。P0全量入口数仍按463/463记载，剩余未解释项仍开放。


### P0/B9 OCR 推理解析与检测接口全文/调用链增量（2026-12-06）

- `DetectionEngine` (`ocr-plugin/src/main/java/com/paddle/ocr/engine/DetectionEngine.kt:25–88`) 以唯一定义同时暴露Bitmap入口和Mat入口：Paddle SDK的`OCREngine.runWithOwnedMat`传入逐图片`detMaxSideLimit`到`:105`，然后由该Mat overload调用`DetPreprocessor`→`ORTSessionManager.runDetection`→原`DBPostProcessor`。结果携带shape和分阶段耗时供`OCREngineResult`/service diagnostics。全模块未见直接测试构造DetectionEngine，覆盖目前来自`OcrPluginRuntimeProtectionTest`对单图跨检测/识别总deadline和尺寸limit、`OcrEngine`流水线；算法及两个入口职责不同，不合并/不退役。
- `ModelConfig.parse` (`ocr-plugin/src/main/java/com/paddle/ocr/model/ModelConfig.kt:10–94`) 唯一生产caller为`OCREngine`构建时`:44`读识别模型字典。它只接受绝对普通文件或asset，统一换行，要求`PostProcess`下有`character_dict`，拒绝空字典并按YAML单/双引号规则解析、补空格字符；错误统一包装`OCRError.ConfigParseFailed`。全仓无其专属单测命中；上线风险为模型配置解析合同应在插件模型完整性测试中持续保护，当前处置KEEP、记录测试覆盖缺口，不以未发现单测为退役证据。
- 这两文件从既有PARTIAL转为已全文核验，调用图引用检索：`rg -n 'ModelConfig\.parse|DetectionEngine\(|detMaxSideLimit' ocr-plugin/src --glob '*.kt'`；没有发现旁路实现或HTA业务授权职责。P0未完成项仍保持开放，本次未做源码或测试变更。


### P0/B9 私聊正文结构与OCR坐标裁切全文/调用链增量（2026-12-06）

- `MomoChatTextContainerPolicy` (`app/src/main/java/com/freedom/adapters/social/momo/MomoChatTextContainerPolicy.kt:6–69`) 当前由`MomoChatMessageReader.kt:533,702,720,735`及`MomoChatRowCandidatePolicy.kt:107,112`生产消费，判定消息必须在message_root/message_content_layout及正式容器支路；资源ID缺失时，只接受唯一message_root下正确左右方向层级、唯一不可交互TextView叶子和完整单链树。`MomoIdentityProfileRecoveryTest.MomoChatTextContainerPolicyTest`、`OcrProtectionTest`与`MomoPrivateFollowUpRecoveryTest`覆盖正式正文、卡片标题/控制、消息树损坏和负例。B47归一/词表共享须维持该结构正向准入和正文不得被宽contains规则误滤；此组件有独立职责，KEEP。
- `MomoOcrCropGeometry` (`.../MomoOcrCropGeometry.kt:9–76`) 唯一生产caller为`MomoChatMessageOcrProcessor.kt:577`，把确认后的body/bubble bounds经root屏幕边界裁切、8px padding、尺寸缩放/bitmap边界clamp成安全crop；无效尺寸、空边界、空交集和小于8px区域返回null。`OcrProtectionTest`对坐标映射和crop范围有单测。它不判定身份或消息准入，不与截图获取合并，KEEP原有坐标和裁切算法。
- 全文读取并按`rg -n 'MomoChatTextContainerPolicy|MomoOcrCropGeometry' app/src/main app/src/test --glob '*.kt'`回查生产与测试引用。此处不更改B47处置或任何OCR证据断言，不扩张至图片内容算法。

### P0/B9 私聊OCR结果语义与筛选证据读取全文/调用链增量（2026-12-06）

- `MomoChatOcrResult` (`app/src/main/java/com/freedom/adapters/social/momo/MomoChatOcrResult.kt:8–85`) 是processor `MomoChatMessageOcrProcessor.kt:172+`到`MomoChatMessageReader.applyOcrResults(:275+)`的短生命周期传输DTO：保留 legacy chinese/latin归档字段以兼容PP-OCRv5样本、独立P0质量/Token/P2投影、批次ID及失败/取消/失效/退避/正常空结果不同分类；`hostBatchTimeout`标记所有目标失败并要求新鲜截图重试，`toString`对OCR正文与中英文映射脱敏。`OcrProtectionTest`的`MomoChatOcrResult`用例覆盖EMPTY与FAILED分离、取消、失效、BUSY和宿主超时。KEEP当前结果合同，不混并三种证据层。
- `MomoConversationFilterEvidenceParser` (`app/src/main/java/com/freedom/adapters/social/momo/MomoConversationFilterEvidenceParser.kt:11–100`) 生产caller为`MomoSayHiAccessibilityInspector.kt:651`完整列表行和`MomoSocialAdapter.kt:3995`已获授权资料访次；它读取可见唯一资源节点，仅从已验证的profile容器内匹配距离+活动组合、三类相对时间以及badge同级图标数字推导年龄，冲突/多值/树截断/错包均回UNKNOWN/空证据；不会获取页面、保存原始文本、改变身份指纹或取得页面准入权。`MomoIdentityProfileRecoveryTest.MomoConversationFilterEvidenceParserTest`覆盖冲突距离、未知格式/溢出、唯一徽章结构、资料页完整性。KEEP既有用户过滤输入，未知不自动排除/放行。
- 全文与生产/测试引用已分别用`rg -n 'MomoChatOcrResult|MomoChatOcrDisposition|hostBatchTimeout' app/src/main app/src/test`及`rg -n 'MomoConversationFilterEvidenceParser' app/src/main app/src/test`核对；无退役候选或共享架构新入口。当前审阅增量只补证据，未运行测试、未改任何业务代码。P0仍开放。

- 检查点提交 `8db92c3d28a9df95a4aaf7d2598fc98b80f10cff` 的 Freedom CI `47666041619` SUCCESS：架构/动作安全/资源、全部Gradle测试和结果门禁、Freedom/OCR debug APK及适用签名均成功；CodeQL与发布条件性SKIPPED。CI不证明真机或未施工HTA行为。

### P0/B9 用户启动参数与偏好持久化增量核验（2026-12-06）

- `TaskLaunchParameters` (`app/src/main/java/com/freedom/application/TaskLaunchParameters.kt:8–43`) 经`ConfigurationHome`编辑、`AppCompositionRoot` repository注入；`AppCompositionRoot.kt:834,1166–1174`按运行任务读取会话过滤/文字与图片发送阈值/图片资源URI。该模型承载用户参数、图片发送依赖校验及有序导入去重，不做准入授权；`RunSessionLifecycleProtectionTest.TaskLaunchParametersTest`覆盖默认0值、筛选映射、threshold依赖、URI保序/去重和原值不可变。KEEP用户可配置合同。
- `TaskLaunchParametersStore` (`app/src/main/java/com/freedom/data/TaskLaunchParametersStore.kt:9–81`) 是唯一生产repository实现，经`AppCompositionRoot.kt:160–161`建立。`read/write`规范化数值；新ordered-JSON资源列表优先，旧StringSet做一次稳定排序回退；旧reply/image limit键作为缺省迁移；旧online-only只初始化新默认且不再启用，obsolete development authorization两个key只删除不读/不重新arm。`test_responsibility_ownership.py:1162`锁定弃用在线标志处理，未发现偏好层端到端迁移fixture（需作为测试覆盖限制留项），不得据此删旧读取兼容。B-50 KEEP。
- 用`rg -n 'TaskLaunchParameters|TaskLaunchParametersStore|freedom_task_launch_parameters|reply_limit|image_pre_reply_limit|online_only' app/src/main app/src/test tools/architecture`核对调用与旧键。P0当前仅添加证据，未重写持久层/规范、未把旧偏好标记为已删除。

### P0/B9 相册目录与相册内执行target全文调用链补充（2026-12-06）

- `MomoAlbumDirectoryInspector`全文确认目录window增代次、完整tree唯一列表/目录行/数量的`isConfirmed`仍由`MomoImageSendTransactionController.kt:156`实际生产消费；新进入目录的轻量`resolveFreedomName`/`isNewDirectoryWindow`用于`MomoSocialAdapter.kt:6901–6927,7304`，只返回当前窗口里唯一Freedom名称位置和可选数量，随后adapter仍将目标限制到名称矩形。旧`resolveFreedom`只有`MomoPrivateFollowUpRecoveryTest.kt:794,798–799`，要求完整目录list、全层级唯一名称、正数数量并验证几何containment；它不能替代新轻量生产入口。`MomoAlbumDirectoryInspectorTest`覆盖新window、错包/同窗/截断/重复list/跨窗/重复目标、零数拒绝和Activity缺失下只读目标。
- `MomoFreedomAlbumInspector`全文确认生产只使用`ownedSelectionTarget/ownedUnselectedTarget/ownedSendTarget` (`MomoSocialAdapter.kt:6946–6968,7294,7299`; `MomoImageSendTransactionController.kt:160,240–242,261`)，需要同包、非截断EPHEMERAL的Freedom标题，选择按钮唯一可见可点；重试要求同树发送数为0；发送需要当前发送按钮数恰为1。全页`inspect`/`selectionCount`目前只有`MomoIdentityProfileRecoveryTest.kt:3828–3844`直接测试引用，重扫整屏/相册网格，并与局部步骤target存在重复；P4迁移必须先将完整网格、重复selector、错页、截断和选择数保护转移到现有owned调用者测试，再方法级删除，不能删除Inspector文件或owned职责。
- 查询命令：`rg -n 'MomoAlbumDirectoryInspector|MomoFreedomAlbumInspector' app/src/main app/src/test --glob '*.kt'`。本次为B-27调用裁决和两个部分文件全文核验，不退役方法、不修改选择或发送门禁；测试中旧接口仍在，故当前处置为KEEP到P4等效迁移，不伪报REMOVED。

### P0/B9 私聊暂时空树重试策略全文/调用链核验（2026-12-06）

- `AiReplySessionTraversalCoordinator` (`business/src/main/kotlin/com/freedom/features/aireply/AiReplySessionTraversalCoordinator.kt:10–41`) 当前唯一生产构造点为`AiReplyObservationRuntime.kt:705`，注入共享`RecoveryScheduler.fastRetryDelaysMs()`；仅当snapshot严格属于TEMPORARILY_UNAVAILABLE才由runtime用于暂时空root观察。快速延迟用尽后继续低频只读检查，计数器与snapshot recovery episode分别管理；reset不会清除episode起点，必须收到fresh page proof才更新。单测`BusinessMessageSessionProtectionTest`：5566+覆盖注入节律、空root持续重试、共享delay一致及reset行为；`BusinessRecoveryProtectionTest`和招呼黄金闭环保护中央延迟500/1000/2000/5000/10000/30000ms及上限。
- 对照B-30：此类本身不内置另一组默认数字，属于独立私聊空root episode状态；只在P4迁移`MomoSayHiListSnapshotRecoveryPolicy`精确重复delay表时保留可测试注入与窗口/尝试状态，不把私聊/招呼episode合并，也不改变原低频等待。该短文件已全文与唯一构造、状态消费者核对；未改策略或节律。

### P0/B9 Android component与无障碍配置入口全文核验（2026-12-06）

- `app/src/main/AndroidManifest.xml`全文与所有声明caller核对：launcher为`MainActivity`; `FreedomAccessibilityService`由系统BIND_ACCESSIBILITY_SERVICE保护并加载唯一`@xml/accessibility_service_config`; `FloatingWindowHostService`和`MonitorKeepAliveService`均非exported；OCR FileProvider非exported并只授权URI；boot receiver只接收BOOT_COMPLETED并由持久运行意图作read-only恢复。可见插件由signature permission保护，宿主同时声明插件package与AutoJS/Freedom action visibility；不可按“组件不是主任务入口”删注册。
- `accessibility_service_config.xml`读取能力限包名`com.immomo.momo`，请求交互窗口/资源ID/必要事件、可访问树、截图、手势，100ms通知timeout；触摸start/end由该唯一service事件流上报。它是动作与观察底层权限能力配置，不应拆成按业务的一组平行服务或在HTA调节权限。架构保护在`test_entry_authorization.py`与`test_gesture_safety.py`中覆盖“不要求canDrawOverlays作为监控或手势可视化的直接前置”。
- `gesture/gesture-android/src/main/AndroidManifest.xml`只有空library manifest根节点，无service/activity/provider/permission，实际平台派发能力由Android module Kotlin实现接入；不能因空文件误认平台模块无运行时能力或删掉应用manifest服务配置。
- 关联源码：`FreedomAccessibilityService.kt`从`FreedomApplication`建service依赖；`AppCompositionRoot.kt:1424`与`MainActivity.kt:319,326,2119,2136`管理keepalive；`MonitorOverlay.kt`管理浮窗；`OcrPluginInstaller.kt:147`取得URI授权。三份XML此前为PARTIAL_ENTRY，本轮完成全文/注册和关键owner核验，无改manifest/config。

### P0/B9 AI模型共享HTTP底层全文/调用者核验（2026-12-06）

- `AiHttpTransportSupport` (`app/src/main/java/com/freedom/adapters/ai/AiHttpTransportSupport.kt:12–105`) 由`DeepSeekAiModelTransport.kt:27–35`及`OpenAiCompatibleAiModelTransport.kt:171–179`共享；供应商专属payload/response仍归各自transport。公共底层强制HTTPS、禁redirect、按用户timeout设connect/read timeout、有界request/response、分类HTTP 401/403/404/408/413/429/5xx、对异常包装真实retryable语义，且在所有路径`disconnect()`。`AiTransportSecurityProtectionTest.AiHttpTransportSupportTest`覆盖HTTPS拒绝、边界大小、状态码、timeout、response parsing和secret diagnostic不泄露。
- 仅有一个共享无状态协议层，不是并行协调器；KEEP所有现有网络/保密门禁。文件此前为PARTIAL_B8，本轮全文与两供应商唯一生产caller及测试引用核对，无HTA目标动作/准入权。

### P0/B9 弹窗候选page-aware结构策略调用核验（2026-12-06）

- `MomoPopupCandidatePolicy` (`app/src/main/java/com/freedom/adapters/social/momo/MomoPopupCandidatePolicy.kt:11–114`) 由唯一扫描器`MomoPopupInspector.kt:392–451`生产消费；只抑制招呼carousel已识别deck内弱几何overlay和聊天已识别内联卡片，不抑制显式Dialog/Popup class、deck外已dismissable target或未知遮挡。`candidateScore`维持dismissable优先于Dialog，`isExpectedDeckCandidateSuppressed`再次要求精确已知Activity/deck且非Dialog。`MomoPrivateFollowUpRecoveryTest.MomoPopupCandidatePolicyTest`覆盖页面/内联例外、已知deck和未知dismissable/对话框负例。
- 这不是B-46候选旧整扫描的替代：`MomoPopupInspector.inspectWithDeadline`继续查完整节点树/普通popup，`inspectBlockingOverlay`由`MomoGesturePageReadinessInspector`及`MomoSocialAdapter`安全调用，必须独立保留敏感和未知遮挡的blocking结果。不得以候选评分为由合并不同输出或让普通扫描结果直接放行动作。核验生产引用：`rg -n 'MomoPopupCandidatePolicy|inspectWithDeadline|inspectBlockingOverlay' app/src/main app/src/test --glob '*.kt'`。

### P0/B9 私聊页面诊断格式全文/隐私调用链核验（2026-12-06）

- `AiReplyPageDiagnostics.kt` 全文为纯格式化：`AiReplyObservationRuntime.kt:3232`只在观察状态/页面key变化时调用`summarize`，`:11267–11289`对结构证据逐项格式化并按预算分块。摘要只输出计数、几何/结构属性与页面识别类别；chat-list文本仅统计可读来源与数量，不输出名称/预览；节点详情不序列化节点文本、description或联系人数据。节点树探针显式标为只读且不参与消息读取。
- `AiReplyObservationRuntimeProtectionTest.kt:10008–10020`保护截断、chunk数/每段长度、路径/层级/结构标记及敏感正文sentinel不输出。`formatNodeEvidence`由runtime一次引用，不是未用可删除符号。处置KEEP诊断与隐私过滤；不得将日志字段作为业务裁决事实或扩展日志持久化。

- 检查点 `ed3e2d0a94c6e2b608c32a86df4302a2fc631b4f` 的Freedom CI `47666380591`已SUCCESS；架构/动作安全/资源、完整Gradle测试/业务结果门禁、Freedom/OCR APK和适用签名检查通过，CodeQL及发布条件性SKIPPED。

### P0/B9 运行诊断端口全文与B41 legacy/typed ingress所有权核验（2026-12-06）

- `RunDiagnosticsPort` (`app/src/main/java/com/freedom/application/ports/RunDiagnosticsPort.kt:11–105`) 是应用面唯一抽象；实际单一production owner `RunDiagnosticsManager` 通过`AppCompositionRoot.kt:154`注入。端口涵盖同一run的typed记录/异常、原run callback、sealed export、既有OCR screenshot/tree及独立OCR test证据，端口默认no-op保障轻量fixture/非生产实现，不表示生产sink缺失。
- B-41相关：legacy string通过`RunDiagnosticsManager.recordLogWithOrigin`脱敏、`RunLogBudgetPolicy.toEvent`兼容分类与统一sequence/dedup后进入相同store；typed入口`recordInput/recordInputForRun`通过`recordTypedInput`保持caller既定dedup admission。`recordLogForRun/recordLogForCycle`拒绝迟到回调借用新run；`AppCompositionRoot.kt:320,878–879`是受源cycle/run绑定的legacy消费者。没有发现额外独立运行时log中心，也不能在P5前删除历史schema/展示formatter或旧输入兼容。旧文本分类迁移需逐producer迁移及一致性测试，尚未实施。
- 该端口此前PARTIAL_B7全文现已核验；`RunDiagnosticsManager`全生命周期与消费者仍有其他覆盖条目，不能据这一接口全文宣布B-41或全部诊断治理完成。未改端口或治理规范。

### P0/B9 招呼资料滑动退避门与真实派发事实核验（2026-12-06）

- `MomoSayHiProfileDeferredRetryGate` (`app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiProfileDeferredRetryGate.kt:25–98`) 由单一`MomoSocialAdapterComponents.ProfileCapture`持有 (`MomoSocialAdapterComponents.kt:358,796`)；adapter实际启动/完成分支消费`:8451,8459`。它不授权初次动作、不拥有真实滑动预算，只把明确`ActionDispatchFact.NOT_DISPATCHED`按请求ID/精确window身份存为run-volatile退避；COMPLETED清空，UNKNOWN不重试、不重置。callback缺失由`GestureSubmission.reconcilePlatformAttempt`归类，不能假定一定未派发。尝试必须等fresh完整资料页和current window，当前跨窗口代次重置，重复同request不会虚增。
- `MomoIdentityProfileRecoveryTest`和`MomoReceivedGreetingsProtectionTest`覆盖deferred/完成/未知结果、same-window节律、去重及终态; 与`MomoSayHiListSnapshotRecoveryPolicy`的列表采样恢复不同，这是两个不同事务/失败事实，不能把局部退避状态合并删除。B-30只去掉招呼列表的默认数值重复后继续使用共享`RecoveryScheduler`，保留这一实际未派发retry安全事实。

### P0/B9 招呼详情返回控件与头像row tap几何全文核验（2026-12-06）

- `MomoSayHiCardListTapPolicy`精确限定NewSayHiCardActivity唯一可点击`close_container`里的“列表”文本并返回text bounds；生产adapter在`MomoSocialAdapter.kt:2390,2506`对窗口/路径/边界作双样本重核后才通过现有手势派发，单独处理资料详情返回。测试`:2965+`覆盖缺失/重复/不可点、错Activity、屏外、移位/旧采样/错窗/截断等拒绝与稳定正例。
- `MomoSayHiTapReadinessPolicy`是另一个头像/列表行目标的几何可用性投影，由`MomoSocialAdapter.sayHiTapReadiness` (:3924+)消费：fresh、package及current window缺失则REACQUIRE；可见target或preferred rect不在display才NEEDS_SCROLL；只判断几何边界，不授权点击。测试`:4291+`保护失效快照/窗口及所需scroll情况。两者目标控制、交易阶段与owner不同，不合并成泛用tap门禁。
- B-13只可在已授权事务内逐处迁移被重复的完整Activity/卡片owner判断；不得删掉唯一列表文字/准确tap bounds/双样本与fresh window/gesture检查，也不得把头像触控滚动可见性误当页面准入。本文为完整源码与测试caller核查，尚不执行P2/P3迁移。

### P0/B9 正文与UI提示过滤调用交叉核验（2026-12-06）

- `MomoChatUiTextFilter`完整清单是规范化后精确相等的Momo非消息UI文本；生产用于OCR候选映射仅拒绝未经结构归属确认的文本(`MomoChatOcrCandidateMapper.kt:29`)，而`MomoChatMessageReader.kt:811`会与`MomoChatMessageTextEvidencePolicy.isNonMessageUiText`合并判定。后者另维护系统消息匹配及更宽的结构词组匹配：B47只能共享规范化实现，但须保留精确提示词与较宽系统/噪音分类的差异，不允许contains“图片/发送”等词过滤正式已确认正文。
- `MomoIdentityProfileRecoveryTest`的filter用例`:3189–3217`覆盖提示词、标点空格归一以及正式正文含“关注/发送图片”仍不是UI文字；OCR正文正反例在`OcrProtectionTest`与`MomoIdentityProfileRecoveryTest.MomoChatMessageTextEvidencePolicyTest`。这是正文内容安全过滤链，KEEP不同证据的分支，并行阈值不视为重复。

### P0/B9 浮窗宿主Service生命周期全文核验（2026-12-06）

- `FloatingWindowHostService` (`app/src/main/java/com/freedom/adapters/accessibility/android/FloatingWindowHostService.kt:13–67`) manifest注册为非exported、not stopWithTask；`MonitorOverlay.show/setHostActivityVisible`启动时检查用户偏好及overlay授权后调用idempotent `ensureStarted`，service重建回调由MonitorOverlay重新挂接launcher/menu，销毁时依附件状态恢复或停用并schedule sticky restart。当前始终有`MonitorOverlay`生产caller，`test_lifecycle_recovery.py:962–978`覆盖host service、START_STICKY、registered manifest与destroy fallback。
- 保留独立宿主生命周期及MonitorOverlay既有窗口/权限归属；它不持有HTA业务写授权或第二套观察service，不可因浮窗是辅助工具移除服务。全文核验，不改浮窗默认/权限或生命周期。

### P0/B9 手势设置提供者与执行链参数所有权核验（2026-12-06）

- `MomoGesturePolicySettingsProvider` (`app/src/main/java/com/freedom/adapters/android/gestures/MomoGesturePolicySettingsProvider.kt:17–78`) 在`AppCompositionRoot.kt:792+`作为现存唯一`GestureRuntime` settings provider接线。它只提供用户保存的curve/frequency及已裁定motion/pause/pre-dispatch参数，不生成坐标或gesture path；默认频率通过`GestureTuning.currentFrequencyHz`加载并按现存最大ratio夹紧。P1不得修改这组默认参数、时间节律、几何、采样/校准数据或算法；只迁移业务owner之外的准入检查。
- `GestureDynamicsPolicyTest`及`GestureRuntimeProtectionTest`的既有profile/分布/serial-dispatch测试覆盖动量配置、延迟期间保留队列槽与撤权；该文件没有单独provider fixture，应用CI会编译组装真实接线。保持实际公共runtime和唯一provider，不添加第二settings或gesture API。

### P0/B9 AI回复个性化持久化/消费合同全文核验（2026-12-06）

- `AiReplyPersonalization` / repository interface (`business/.../ai/AiReplyPersonalization.kt:1–122`)由`AiReplyDraftCoordinator`消费；`PersonalizationScreen`维护用户设置，`AppCompositionRoot.kt:175–176`唯一production实现`AiReplyPersonalizationStore`。风格enum产生供应商无关自然语言提示；自定义说明限制500字符并清理控制字符，仅作为低优先级表达偏好且明确不得覆盖事实、安全与任务要求。持久层枚举遇到未知名回默认，兼容旧`CONCISE`长度映射至SHORT；不含供应商API credentials。
- `AiReplyDecisionAndDraftProtectionTest`覆盖默认/归一、长度限制、提示生成和决策链；`AiReplyPersonalizationStore`没有独立preferences migration test，现记录adapter测试证据缺口，保持旧配置兼容而不删除。该项属B-50 user settings/upgrades，跟会话过滤参数分开，KEEP独立职责。

- 检查点 `7771061a5368fbc6a6e9135c4f3c689b9ffa78ad` 的Freedom CI `47666622598` SUCCESS：架构/动作安全/资源、全Gradle测试和结果门禁、Freedom/OCR debug APK与适用签名均成功；CodeQL/发布条件性SKIPPED。

### P0/B9 Activity只读恢复coordinator全文/调用链核验（2026-12-06）

- `AndroidForegroundActivityRecoveryCoordinator`全文(`app/src/main/java/com/freedom/adapters/accessibility/android/AndroidForegroundActivityRecoveryCoordinator.kt:10–111`)由`AppCompositionRoot.kt:525–550`注入TaskScheduler、runRequested、当前Activity、只读evidence reader与明确验窗回调，不注入gesture/UI navigation capability。仅当run requested且Activity空时启动；window transition清空样本；两次独立同`ActivityReadOnlyEvidence`样本相隔350ms后，owner还需重新检查实时 package/window/generation 并让tracker接受；pending错误仅read-only 5秒重试，停止/窗口变更通过epoch使旧callback失效，调度拒绝后可重新arm。
- `AndroidServiceLifecycleProtectionTest.AndroidForegroundActivityRecoveryCoordinatorTest`覆盖同窗两样本、调度器拒绝后重开、window身份变化清样本、平台window state复核/精确generation、不足Usage权限绝不恢复和read-only backoff、disconnect/run stop旧callback无效、transition重新采样。保留故障Activity证据回收，不将其当普通访问启动/授权机制；不要求已合法页面必须先恢复Activity才可观察。

### P0/B9 window Activity线索tracker及真实事件回收边界全文核验（2026-12-06）

- `AndroidWindowContextTracker.kt`全文(`app/src/main/java/com/freedom/adapters/accessibility/android/AndroidWindowContextTracker.kt:23–148`)由`AppCompositionRoot`单例注入：窗口Activity event可确认同window/gen线索；普通观察root跨generation允许保留已观察Activity，但recovered-readonly Activity只允许原generation；错误/缺window身份从不授权root。回到原平台window要以同window event候选通过独立双样本coordinator验证，且限制最近两个真实确认平台窗，异常中断discard。`dialog.h`只作独立实时window遮挡线索并保持到Activity transition/实时window核实，不是profile Activity/有效期授权。
- `AndroidPageObservationProtectionTest.AndroidWindowContextTrackerTest`覆盖window/generation隔离、event优先、回原窗明确复核、只存真实事件、清失效候选、缺window ID和独立dialog生命周期；`AndroidServiceLifecycleProtectionTest`另外贯通真实恢复coordinator。此线索不能转作正常页面准入、写权限或跨Activity继承；HTA P1须保留真实窗口代次隔离。

### P0/B9 Android Activity证据读取器全文/只读边界核验（2026-12-06）

- `AndroidUsageActivityEvidenceReader`全文(`app/src/main/java/com/freedom/adapters/accessibility/android/AndroidUsageActivityEvidenceReader.kt:18–204`)由`AppCompositionRoot`作为activity recovery coordinator唯一source注入。优先只重验原始平台事件候选，需当前 active target APPLICATION window及generation前后不变、target包一致、候选不变；否则在Android Q+要求显式Usage Access，解析30分钟生命周期事件并封顶6000项，PAUSED/STOPPED/后来其他应用都会撤销早期Resume。active target window需同时与`rootInActiveWindow`及service.windows中的同ID、active/focused APPLICATION root包一致；所有root/window在finally recycle。任何许可/服务/数据缺失、溢出、窗口变化都返回Pending，不从树推断Activity。
- `AndroidServiceLifecycleProtectionTest.ActivityUsageEvidenceResolverTest`覆盖正常Resume、pause/其他应用失效、后续目标Resume恢复、非Activity widget拒绝、缺失/过期不猜测；coordinator tests覆盖未给出证据时永不接受。系统Usage Access/真实平台窗口转场本次未真机执行，设备项为NOT_RUN。

### P0/B9 Android事件格式化与来源边界全文核验（2026-12-06）

- `AccessibilityEventFormatter.kt`全文件是Android type名称映射、已复制`AccessibilitySourceSnapshot`的坐标与能力展示、以及友好事件说明；唯一content/description只取首个非空且最多100字符。它由pipeline/forwarder显示/转发、AndroidAccountBrowseWorkflow记录全局事件和AccountBrowse适配器诊断显示使用，不能作为安全动作坐标或真实输入来源。sourceDetails明确控件bounds不是手指坐标。
- `AndroidPageObservationProtectionTest.AccessibilityEventFormatterTest`验证来源缺失、viewId和控件能力/坐标，保留边界说明；B-34中的动作事实必须消费结构化`inputOriginDecision`与touch flags，而不要从此人类可读摘要分类。该格式化显示职责KEEP，全文和五个caller复核完成。

- 检查点 `972de5809448bcfda50409dc31cc668df33cb44d` 的Freedom CI `47666907272` SUCCESS：架构/动作安全/资源、全部Gradle测试及结果检查、Freedom/OCR debug APK与适用签名均成功；CodeQL/发布条件性SKIPPED。

### P0/B9 Android Node snapshot reader全文与字段/遍历证据核验（2026-12-06）

- `AndroidNodeSnapshotReader`全文共358行(`app/src/main/java/com/freedom/adapters/accessibility/android/AndroidNodeSnapshotReader.kt:21–358`)，经`AndroidAccessibilityGateway`唯一实例化(约`:134`)并于`:218,272,376`对现有inspect请求快照。节点按宽度优先队列绑定path/depth/window；单字段异常进入failed evidence并用安全默认，platform/version差异列unsupported；`textCapture=NONE`不读任何文本/label并标注not-captured，EPHEMERAL是短时字段副本，不在服务端持久化。maxNodes/maxDepth/deadline和child读取异常分别产生truncation/stop reason；每个节点、被丢弃queued child及根node均在finally recycle。到达精确node budget且无剩余child不误报截断。
- 这是唯一把Android短寿命节点投影为平台中立树证据的实现，不持有页面授权/gesture能力；未知/未采集/读失败/截断必须按真实`AccessibilityNodeCaptureEvidence`消费，不能改成空字段即确认。引用检索：`rg -n 'AndroidNodeSnapshotReader|inspectRoot\\(' app/src/main app/src/test --glob '*.kt'`。未找到该Reader的Android直接单元夹具；底层snapshot consumer与架构预算测试不等于真实平台节点release测试，此验证缺口记录至P6，不在P0制造不受支持的通过声明。

### P0/B9 招呼列表快照/手势串行节律与B30 duplicate范围核验（2026-12-06）

- `MomoSayHiListSnapshotRecoveryPolicy`全文及owner引用(`MomoSocialAdapter.kt:326,5800–5845,5882,6012,6453–6535`)确认：同一组件同时串行化列表快照与gesture（不得正在滑动/读树/settle期交叠），未派发gesture无settle/失败计数，已结束gesture采用可注入250–420ms settle，完整采样后清窗口重试计数；不完整列表快照按唯一window key重试且不限次数。它不是单纯retry delay函数。
- B-30明确只有constructor `retryDelayRangesMs` 默认表重复`RecoveryScheduler`的500/1000/2000/5000/10000/30000ms；不能因消除此表而删本组件状态/串行门。`MomoReceivedGreetingsProtectionTest.MomoSayHiListSnapshotRecoveryPolicyTest`保护单读/单手势互斥、settle、window reset、变量注入、无限读重试及各既定数值；P4做方法级共享迁移时保留其测试注入合同并维持完整矩阵。

### P0/B9 私聊正文/媒体类型与OCR token分类策略全文核验（2026-12-06）

- `MomoChatMessageTextEvidencePolicy.kt`全文件(约220行)承担消息行内部正文候选、媒体/动态/互动卡/表情互斥分类、bubble宽度裁切及OCR token重建/visual-only UNKNOWN投影。生产consumer分布在`MomoChatMessageReader.kt:492,576,613,626,629,740,811–835,1063–1064`、`MomoChatTextContainerPolicy.kt:22`、`MomoChatRowCandidatePolicy.kt:117,156`和`MomoChatOcrCandidateMapper.kt:30`；仅作为已选消息行内部内容语义，不能提供入口页面准入。
- B47具体：本策略的`isNonMessageUiText`规范化后对词集执行equals/startsWith/contains，UI filter只执行精确equals，Reader L811消费两者并集；合并时保留匹配模式不同，不能把词组宽匹配应用于正式正文或覆盖“图片/发送”内容。其独立文本/媒体/emoji/位置算法属于业务合同且用户要求保留。正负证据由`MomoIdentityProfileRecoveryTest.MomoChatMessageTextEvidencePolicyTest`、`OcrProtectionTest`和golden closures覆盖；不要借B47删文本类型/视觉UNKNOWN安全事实。

- 检查点 `731a0678da5d024b937250bb571992369156f6fc` 的Freedom CI `47667219063` SUCCESS：架构/动作安全/资源、完整Gradle测试与结果门禁、Freedom/OCR debug APK和适用签名全部成功；CodeQL与发布条件性SKIPPED。

### P0/B9 招呼入口安全target策略全文/调用链核验（2026-12-06）

- `MomoReceivedGreetingsEntryTapPolicy` (`app/src/main/java/com/freedom/adapters/social/momo/MomoReceivedGreetingsEntryTapPolicy.kt:23–144`) 独立核对收到招呼主列表label，而非招呼详情页的`MomoSayHiCardListTapPolicy`。生产`MomoSocialAdapter.kt:2235,2325,2780`在窗口检查后重复验证现树双样本稳定、准确标签路径和clickable parent、屏幕containment及拒绝/通过/接受负例；全宽列表row合法，only oversized tall row拒绝，按label精确tap bounds交给现有gesture safety。
- `MomoReceivedGreetingsProtectionTest`入口测试`:395–444,1506–1603`覆盖唯一/缺失/重复标签、控件、禁用、屏外/过高父级、危险按钮、不同window/时序/位置和正例。此为已确认主入口的局部动作目标安全，不是多余的业务准入owner；P2整合不得扩大到所有列表文本或删除实时双采样/动作授权。

### P0/B9 Android event pipeline全文及唯一业务entry/去重顺序核验（2026-12-06）

- `AndroidAccessibilityEventPipeline`全文 (`app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityEventPipeline.kt`) 唯一归一化/事件路由owner，所有目标业务与独立全局触摸统一进`UnifiedAccessibilityEntry`，无第二dispatch callbacks。Service仍负责生命周期/run权限和窗口转换前的代次通知；global touch在API边界不读event.source/text/description，先经GLOBAL_TOUCH路由，AccountBrowse/Nearby加`inputOriginDecision`交唯一entry、AI丢弃、无active mode只记录read-only。目标route前更新同window Activity evidence与page observer；Activity发布先于可见日志dedup。
- AccountBrowse全部目标事件在log dedup前送统一入口并写一次log，再手动fallback；AI点击在dedup前保留短期source evidence，但非click仍维持原log后page observation，不走动作决策；AI正文在normalization不采集/日志。Nearby导航只在目标包事件更新InputOriginClassifier临时transition。其他/null包事件不获业务/导航authority。
- `AndroidPageObservationProtectionTest.AndroidAccessibilityEventPipelineTest` (L77+)覆盖Browse pre-dedup唯一entry、AI click/source双事件/非click顺序、AI touch不pause/转发、window Activity update先于dedup、重连后fresh event、未知runtime redaction、payload不持久化、不会误用gesture反馈等。该文件此前PARTIAL_B2，本轮全文与唯一消费链复核；B34保留未知/全局手指源不可推断、日志格式非控制事实，不能因为测试已有而删有效断言。

### P0/B9 有界手势时间采样器全文/调用链核验（2026-12-06）

- `core/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureTimeDistributionPolicy.kt` 是手势等待分布唯一shared sampler：只接受合法bounded uniform/truncated-normal/truncated-lognormal profile，禁用返回0，采样超界最多拒绝64次后FAIL，不将invalid sample clamp到边界制造概率尖峰；Box–Muller轨迹与统计分布原样保留。
- `GestureDynamicsPolicy.kt:208,299`是算法生产调用，`GestureDynamicsPolicyTest.kt:514–539,631–636`覆盖确定性seed、边界失败、disabled零值与最长上界；该策略是业务前手势节律/算法合同，不是HTA授权层。用户明确要求保留，KEEP，不修改算法或节律。

## P4 批次 1：招呼列表恢复退避与行目标失败治理（B-30/B-31）

- 状态：已原子提交 `cb4e8fb81736765025dca1dcbe3a4168546de95d` 并推送；CI run `47696845688` 全部通过（含完整业务结果证据、架构和两APK构建）。
- B-30 实施：`MomoSayHiListSnapshotRecoveryPolicy` 移除独立 `retryDelayRangesMs` 六档常量表，`onSnapshotIncomplete` 改调用唯一共享纯函数 `RecoveryScheduler.readOnlyRetryDelayMs(retryAttempts)`。窗口隔离计数、无限只读重试、成功/重置行为不变。`sampleDelayMs` 仅保留给 250–420ms gesture settle 抖动，不再承担固定退避采样或改变手势节律；scheduler 不接管策略状态。
- B-31 实施：`MomoSayHiTraversalState.DeferralKind` 为安全目标复核失败提供显式 `SAFE_TARGET_VALIDATION` 类别；`deferRow` 不再解析 `reason.startsWith(prefix)`。`MomoSocialAdapter` 的目标二次校验失败路径显式传类别、可读失败原因与既有 `failureEvidenceHash`；诊断/持久化原因仍保存，但文案不再决定安全预算。删除注入的 `safeTargetFailureReasonPrefix`、生产专用常量及拼接控制串。checkpoint hash格式、三次有限安全失败预算、耗尽后只读等待、失败证据变更后双新鲜样本恢复、普通临时失败的独立重试逻辑均保留。
- 测试迁移：招呼恢复测试的安全目标场景显式传 `DeferralKind.SAFE_TARGET_VALIDATION`，旧失败原因文本照常保存/检查；新增 `safeTargetBudgetUsesStructuredDeferralKindInsteadOfDiagnosticText`，证明只带旧样式诊断字符串不会耗安全预算，显式类别即使使用普通可读原因也会正确计预算。
- 旧代码退役证据：生产与测试检索确认 `retryDelayRangesMs`、`safeTargetFailureReasonPrefix`、`SAYHI_SAFE_TARGET_VALIDATION_FAILURE_REASON_PREFIX` 均无残留；`sampleDelayMs`、`onSnapshotIncomplete` 的窗口计数/返回合同、`MomoSayHiSafeTargetValidationRetryPolicy` 与 evidence-hash恢复链继续保留。
- 同批 CI 治理修复：`tools/architecture/business_capability_evidence.json` 将B12退役测试映射更新为当前精确窗口许可/viewport测试，并将P4回归项更新为现行断言名，修复P3 CI `47696102622` 对三个旧B12场景及一个旧P4场景的过期引用；未改变任何测试要求或生产业务断言。
- 本地验证：`MomoReceivedGreetingsProtectionTest` + `MomoIdentityProfileRecoveryTest`（app debug 单测）通过；312项架构Python unittest通过；`verify_boundaries.py`、`git diff --check`、验证JSON语法通过。推送后CI成功。
- 差异：生产3个Kotlin文件、回归测试1个Kotlin文件及CI必需的业务证据映射1个JSON文件，加本检查点；无新增/删除源文件。旧策略表、原因前缀控制/常量退役；P3只读滑动许可与B-10/B-11既有阻塞边界未变。
- 下一施工位置：继续P4其余完整业务闭环；保持B-10（访问代次与Activity变化缺少成功/拒绝对照证据）、B-11（`dialog.h` 无已核验页面自身关闭目标，与现行BACK门禁X02冲突）及B-29（媒体/资料页指纹变更证据缺口）逐项隔离，不阻断独立批次。P5后执行P6集中退化回归、全量测试、APK构建、最终SHA CI与待真机清单。

## P4 批次 2：手势运行时未派发事实传递（B-24）

- 状态：已随B-19完整弹窗闭环合并原子提交 `2739cfa4f2bdd18e30e68947a9fc83aecc83ee18` 并推送；CI run `47698801753` SUCCESS（完整工作流）。
- `GestureExecutionResult.dispatchFact` 从仅由status推导的只读属性改为显式事实字段，默认仍保持既有status映射；`GestureExecutionCoordinator` 仅在持有正向平台前撤销证据的四条路径（执行上下文在派发前失效、活动命令派发前撤销、排队命令取消、页面代次变化清除过期排队命令）显式回传 `NOT_DISPATCHED`。派发后平台取消/终态仍使用status默认的 `UNKNOWN`；`COMPLETED` 仍为 `COMPLETED`，未改手势派发/可视化/槽位/算法。
- `MomoInterceptionRecoveryPolicy.admissionStatus` 的 reason 正则与策略包装已移除；唯一适配consumer直接读 `result.dispatchFact`，只有 `NOT_DISPATCHED` 才映射到该child状态机既有 `DEFERRED`分支。取消 reason 内容被改写不再影响回退决策；正常取消不被提升为未派发。
- 验证：`:gesture-runtime:test`通过；`MomoPrivateFollowUpRecoveryTest` app单测通过。运行时测试明确断言 queued/page-transition pre-dispatch 为 `NOT_DISPATCHED`，已平台派发后出现页面切换终态仍为 `UNKNOWN`；适配器保护测试覆盖同样的回退与UNKNOWN重检/限时行为。旧 `pageTransitionBeforeDispatch`/`admissionStatus`符号全仓 `rg`无生产或测试残留；`git diff --check`通过。
- 保留的原因字符串仍仅用于诊断展示，不参与行为分类；未改变私聊拦截开关读取、相册控制、平台终态、撤销状态机或用户触摸控制。
- 下一位置：P4批次3 B-19与本批B-24均已包含在 `2739cfa4`；随后实施B-20结构化obstruction事实。B-18 ACTION_DISMISS授权冲突仍独立阻塞关闭动作契约扩展；B-33/35、B-27/28/46继续逐批施工，不受该冲突阻塞。

## P4 批次 3：弹窗动作与手势派发事实闭环（B-19/B-24）

- 状态：已原子提交 `2739cfa4f2bdd18e30e68947a9fc83aecc83ee18` 并推送；CI run `47698801753` SUCCESS（完整工作流）。
- 合同：`ActionResult`沿用既有`ActionDispatchFact`，旧构造默认正向`performed`映射`PLATFORM_ACCEPTED`、其余保守为`UNKNOWN`；Android Gateway 对租约/ready/window/目标解析等平台调用前拒绝明确返回`NOT_DISPATCHED`，只在进入`performSemanticNodeAction`后分别返回`PLATFORM_ACCEPTED`或`UNKNOWN`。不再把`performed=false`本身当成未执行事实。
- Workflow：语义dismiss只有`NOT_DISPATCHED`才可尝试物理回退；回退前重新检查非敏感弹窗、相同签名、同一精确window及完全一致的关闭bounds/target bounds。`UNKNOWN`/`ADMITTED`/`PLATFORM_ATTEMPTED`不改用坐标、不直接重试，按现有弹窗签名保存未知结果闩锁，只读重扫；弹窗消失或签名改变才重置。仅真实已派发/不确定调用占用既有attempt budget；手势正向未派发结果退款，目标无效/失效不计真实尝试。已接受关闭继续等待重新扫描证明消失，确认仍在时沿用原两次上限和延迟。
- 所有自动动作仍受原Browse节点动作授权、gesture统一通道及popup敏感分类保护。未扩大`ACTION_DISMISS`可适用的弹窗或审批范围；B-18关于当前`ACTION_DISMISS`与规范关系的原冲突仍待既定裁决。
- 新增/迁移测试：`AndroidBrowseWorkflowReturnTest.unknownSystemDismissResultIsNotReplayedOrConvertedToCoordinateFallback`验证UNKNOWN不调用坐标、同popup不二次调用；`onlyConfirmedNotDispatchedDismissMayUseSameFreshCloseTargetAndDoesNotSpendBudget`验证仅已证未派发且bounds未变才尝试回退，未派发不消耗计数、目标变化拒绝。`AccountBrowseSessionStateOwnerTest.unknownPopupOutcomeIsRetainedUntilPopupStateChangesOrSessionReset`验证闩锁的runtime所有权和清理；现有`MomoPrivateFollowUpRecoveryTest`的真实关闭失败预算、未知不重放仍保留。
- 本地验证：`:gesture-runtime:test`、`:business:test --tests BrowseGoldenClosureTest --tests AccountBrowseSessionStateOwnerTest`、`:app:testDebugUnitTest --tests AndroidBrowseWorkflowReturnTest --tests MomoPrivateFollowUpRecoveryTest`通过；`verify_boundaries.py`、`git diff --check`通过。并发测试最初遇到共享Gradle缓存文件模式写竞争，串行单任务重跑通过，未有代码编译/断言失败。推送后完整CI成功。
- B-19当前实现范围完成；P4后续完整业务闭环从B-20结构化obstruction证据迁移开始，独立保留B-18授权冲突和B-29页面指纹证据门槛。

## P4 批次 4：动态浏览遮挡结构事实闭环（B-20）

- 状态：已提交并推送 `f9b4aa5bc6998d2d7e904d743d3122479caacfa6`；完整CI run `47699459433` SUCCESS。
- 实施：`BrowsePageEvidence`增加可空`BrowsePageObstructionEvidence`，来源枚举区分同窗popup与独立dialog window，并携带可用的阻挡window ID。`MomoSocialAdapter.inspectPage`只在确实通过popup检查或观察到dialog window、且保留已有页面身份的分支产出该事实。`AccountBrowseRecoveryExecutor`及workflow现有全部遮挡分流统一消费该结构化事实。
- 旧代码退役：彻底删除以`reason.lowercase().contains(...)`判断“页面遮挡/仅保留上下文/dialogWindowId/modal overlay/遮挡消失”的字符串分类；workflow无任何reason字符串遮挡调用或重复分类器。`reason`保留原诊断用途，安全闸门仍要求原页面置信度、身份/指纹、window/generation、实时目标与popup检查。
- 回归迁移：保留原workflow中的安全阻断位置；原来仅用中文原因模拟遮挡的测试夹具改为真实类型事实。新增测试证明诊断文案可任意改变、包含“遮挡”也不会成为分类输入；真实结构事实会阻止详情确认并保留dialog window ID。
- 本地验证：`:business:test --tests BrowseGoldenClosureTest`与`:app:testDebugUnitTest --tests AndroidBrowseWorkflowReturnTest --tests MomoPageObservationProtectionTest`以`--rerun-tasks`强制执行并通过（67个Gradle任务执行完成）；`verify_boundaries.py`通过、架构gesture safety unittest 23项通过、`git diff --check`通过。CI run `47699459433` 完整SUCCESS。
- 变更：5个既有源/测试文件加检查点，共`+90/-38`行，无新文件；四个生产Kotlin文件+41/-31行，测试+32/-1行，检查点+17/-6行。差异已完成逐文件核验。
- 未解决事项：B-18 ACTION_DISMISS授权冲突、B-10 Activity代次正反例证据缺口、B-11 X02 dialog close目标证据缺口、B-29受授权保护的页面指纹证据缺口均保持未核销，不由本批替代或扩大授权。
- 下一位置：B-33/B-35已在下一批实施；后续P4定向核验B-27相册旧检查方法，再做B-28/B-46图片及弹窗闭环。P5后进入P6集中退化、全量回归、APK构建、最终SHA CI与真机待验收清单。

## P4 批次 5：动态返回观察与未读根节点闭环（B-33/B-35）

- 状态：已提交并推送 `a3456017377d9aadcbee9efec60abd78fe0ec1fd`；完整CI run `47699972345` SUCCESS。
- B-33定向核查：`AccountBrowseRuntime.observeFeedReturn`是唯一生产策略调用，过去固定传`rootAvailable=true`；`AndroidAccountBrowseWorkflow.checkFeedListReturned`在`obtainTargetPageOrPause(pauseWhenUnavailable=false)`无页面根时已先清空返回稳定采样、记录只读等待并重新调度，不能进入policy或授权动作。策略内的`rootAvailable=false/PAUSE_ROOT_UNAVAILABLE`分支及workflow消费因此不可达。移除该冗余入参、枚举和不可达workflow分支；无feed readiness的有效样本仍在截止时间前`WAIT`，到期后只走原`PAUSE_NOT_FEED_PAGE`受控恢复，原位置不匹配/稳定样本分支不变。
- B-35定向核查：跟踪的Kotlin/Java/XML/AIDL/KTS/JSON完整代码引用仅有`SocialBrowsePort.inspectFeedReturn`声明与`MomoSocialAdapter`唯一override，无生产或测试caller；接口/adapter内部合同也未被其他模块消费。唯一真实返回闭环依次调用`inspectFeed`、`captureVisibleFeedSnapshot`、`scrollExecutor.isFeedPositionRestored`与`AccountBrowseRuntime.observeFeedReturn`，并独立要求连续原位置样本。删除闲置接口、`FeedReturnEvidence` DTO及重复root/指纹扫描override；不改变真实列表页+原位置匹配+连续稳定确认条件。
- 测试迁移：保留“无feed readiness截止前等待、截止时不可认作已返回”、正常错误页拒绝及原位置连续样本确认用例；以当前可达的`unavailableFeedReadinessWaitsWhileReturnDeadlineIsPending`与`unavailableFeedReadinessPausesOnlyWhenReturnDeadlineExpires`替代旧假root分支测试，并更新业务结果证据登记，未删业务安全断言。
- 本地验证：`:business:test --tests BrowseGoldenClosureTest --rerun-tasks`及`:app:testDebugUnitTest --tests AndroidBrowseWorkflowReturnTest --rerun-tasks`通过（67 Gradle tasks executed）；架构gesture safety unittest 23项通过；`verify_boundaries.py`、JSON语法、`git diff --check`通过。工作树检索确认`inspectFeedReturn`、`FeedReturnEvidence`、`PAUSE_ROOT_UNAVAILABLE`与`rootAvailable`在app/business实现及测试无残留。完整CI run `47699972345` SUCCESS。
- 差异：7个源码/测试/治理映射文件`+11/-65`行，加本检查点`+17/-6`行，无新增文件；移除一个独立旧返回扫描override和DTO、一个不可达根状态分支及四个旧声明/参数引用；原feed位置/稳定样本路径保留。
- 未核销阻塞：B-18 ACTION_DISMISS冲突、B-10 Activity代次正反例证据、B-11 X02 dialog关闭目标证据、B-29页面指纹证据缺口继续隔离。
- 下一位置：B-27已在下一批实施；随后B-28/B-46图片及弹窗闭环。P5后执行P6集中退化、完整回归、APK构建、最终SHA CI及真机待验清单。

## P4 批次 6：私聊图片相册局部证据接管（B-27）

- 状态：已提交并推送 `509355f7e87fd26144623dc6960b2e3e48bb6c28`。其CI run `47700822848` 因后续PP-DEV提交触发GitHub并发取消；后续完整CI run `47701064367` 对继承B27的B28 HEAD通过，涵盖本批差异。
- B-27迁移：生产路径仍唯一使用`resolveOwned`、真实树`MomoAlbumSelectorInspector.inspect`、`MomoAlbumDirectoryInspector.isConfirmed/resolveFreedomName`及`MomoFreedomAlbumInspector.ownedSelectionTarget/ownedUnselectedTarget/ownedSendTarget`。删除无生产调用的`MomoImageEntryPolicy.resolve`及其过期parent ID字段/常量、`MomoAlbumDirectoryInspector.resolveFreedom`、`MomoFreedomAlbumInspector.inspect`及仅服务全页聚合的Evidence/Candidate DTO；不会删文件、selector.inspect、`isConfirmed`或任何owned target。SelectionCount解析仍是owned选择/发送步骤共享内部能力。
- 测试迁移：私聊图片测试改用生产resolveOwned与owned target：精确唯一可选目标、重复selector、错包/错页/错窗、截断/预算超时、零选择重试、单选发送、多选和非法计数字串都保留断言。Freedom目录target测试转用`resolveFreedomName`并检查其只返回唯一名称bounds/可选count；`isConfirmed`现有完整目录列表/行层级/非截断/同窗断言保留。全页inspect的图片候选/整页统计不对应任何生产消费者，不再冒充业务回归；当前选择只依赖完整且非截断新鲜树上的唯一当步目标，发送仅依赖新鲜树明确单选状态。
- 保留差异：`MomoAlbumSelectorInspector.resolve`为测试专用旧纯策略，测试覆盖重复title/arrow、祖先包含、控件可用/有效bounds；生产真实节点`inspect`没有可直接等价构造的本地Android节点fixture，因此依据任务书“不等价则保留独立合同”条件KEEP，本批不伪称退役。它无生产caller、无接线、无动作授权能力，不阻断其它B27迁移。
- 验证：`:app:testDebugUnitTest --tests MomoPrivateFollowUpRecoveryTest --tests MomoIdentityProfileRecoveryTest --rerun-tasks`通过（65 Gradle tasks executed）；`verify_boundaries.py`、结果映射JSON解析、`git diff --check`通过。旧resolve/full-inspect符号的源码与测试调用检索无命中。
- 差异：7个既有源码/测试/治理映射文件`+47/-130`行，无新增文件。保留相册入口/新目录窗口代次、完整目录认可、真实安全权限弹窗、唯一即时目标及回执事实。
- 未核销阻塞：B-18 ACTION_DISMISS授权冲突、B-10 Activity代次正反证据、B-11 X02关闭目标、B-29媒体页面指纹证据继续隔离；不影响B-28/B-46独立闭环。
- 下一位置：B-28正在实施，随后完成B-46弹窗共享事实闭环；其后完成P5旧链治理批次与P6集中退化/全回归/APK/最终SHA CI/真机未验收清单。

## P4 批次 7：图片消息发送回执身份核验（B-28）

- 状态：已提交并推送 `46a68a57f85b85f1c499a3cfa34ad365bc0d87d1`；完整CI run `47701064367` SUCCESS，覆盖B27/B28当前提交树。
- 修改：`MomoImageSendEvidenceInspector.newImage`不再要求新鲜快照Activity严格等于baseline Activity；`confirmedMessageList`不再把空Activity当作结构读取失败。真实window ID仍必须精确相同，window generation不可倒退，baseline仍绑定原transaction/conversation/lease；目标包、fresh EPHEMERAL完整树、唯一conversation title、composer/emotes、唯一真实消息列表、原count/append边界、行索引、sender、图片状态等真实证据保持不变。没有回执仍为UNKNOWN，不因缺Activity标记发送成功。
- 测试迁移：`MomoPrivateFollowUpRecoveryTest.newOutgoingImageMustBeNewTailOfOriginalChat`现将正例快照Activity置空并保留同一window/新代次和真实新增图片；原错window拒绝保留，增加旧代次拒绝，并继续验证原发送行不重复、非图片/错误append拒绝。
- 本地验证：`:app:testDebugUnitTest --tests MomoPrivateFollowUpRecoveryTest --rerun-tasks`通过（65 Gradle tasks executed）；`git diff --check`通过。无旧同Activity equality或非空Activity门禁残留；完整CI SUCCESS。
- 差异：2个既有app文件，`+3/-3`行，无新增文件；本检查点随本批原子更新。
- 下一位置：完成P4 B-46 popup扫描共享事实与严格安全投影闭环；之后按既有P5/P6批次完成旧实现退役、集中退化和总验收。B-10/B-11/B-18/B-29保留原阻塞范围，不以本批改变裁决。

## P4 批次 8：弹窗检测共享底层事实、保留安全投影（B-46）

- 状态：已提交并推送 `73c94d24b026679c1af689eb6ad6f6e6a44e6716`；Freedom CI run `47701904924` SUCCESS。
- 共享实现：普通`inspectWithDeadline`与严格`inspectBlockingOverlay`均调用现有`MomoPopupCandidatePolicy`的唯一低层事实实现：Dialog/Popup类识别、中心遮挡几何、候选基础优先级、popup/advertising/critical cue、safe-close label/id与危险cue排除。删除Inspector内重复几何公式、重复cue表和双份关闭目标文本分类。已知招呼deck与聊天inline-card仍由原页面专用评分分支裁决。
- 保留隔离：两个有界遍历继续产出各自已有合同，普通`PopupInspection`仍要求自身真实容器/关闭target，严格`SafetyInspectionResult`继续综合活动页上下文、完整节点读取/预算、critical/ad证据与当前候选安全目标。低层普通候选分数不会被当成安全放行或授权；权限/账号/付款等危险label仍不产生safe-close证据。未改扫描上限、deadline、深度限制、节点释放或visible launch-ad观察。
- 测试迁移：新增`ordinaryAndSafetyInspectionSharePopupGeometryCueAndCloseFacts`保护共用class/几何/优先级/cue/关闭目标事实，并验证已知招呼deck仍对弱几何候选抑制；既有MomoPopupCandidatePolicy正负页上下文测试和未知/敏感候选保护保持。
- 本地验证：`:app:testDebugUnitTest --tests MomoPrivateFollowUpRecoveryTest`通过；架构gesture safety unittest 23项、`verify_boundaries.py`、结果映射JSON解析、`git diff --check`通过。完整CI以本批SHA为准并已通过。
- 差异：4个既有源码/测试/治理映射文件，`+121/-85`行，无新增文件；PopupInspector重复候选事实代码删除85行，共享规则唯一落在既有candidate policy，未增加第二个识别器或安全授权中心。
- 未核销阻塞：B-10/B-11/B-18/B-29继续按原授权/证据范围留待Chat裁决或补证；不影响P5/P6剩余合法批次。
- 下一位置：进入P5剩余业务闭环与旧实现退役批次；P6执行集中退化、完整回归、APK构建、最终SHA CI和待真机验收清单。

## P5 批次 1：退役旧式整页边界叠加入口（B-40）

- 状态：已提交并推送 `2f9c9dfcefb1879c3913b5fcf875f935d2c28f61`；其独立CI run `47702429815` 被后继提交触发并发取消，后继完整Freedom CI run `47702804012` 在包含本批的后代SHA `d6aa08aa` 上SUCCESS。
- 定向核查：`OverlayPort.showNodeLayoutBounds/showPersistentNodeLayoutBounds`仅有接口声明、Android override、一个测试fake及架构测试引用，没有业务/生产caller；`NodeBoundsHighlightOverlay.showAll/showAllPersistent/showAllInternal/updateAll`仅服务该端口旧链。全仓Kotlin/Java/XML/架构引用复查确认没有反射或其它调用。
- 迁移与退役：删除旧端口方法、Android转发、纯边界绘制入口和只被旧链触发的`updateAll`；保留`showInteractiveNodeLayoutBounds`→`showInteractiveAll`真实交互检查器、完整新鲜窗口快照、600节点上限、搜索/窗口选择/隐藏/导出与单节点短时高亮。没有改动交互窗口触摸行为、快照清理或安全边界。
- 测试：将架构门禁从断言旧全屏pass-through方法存在，迁为断言旧符号不存在、唯一交互可视化入口仍接入use case及端口；移除fake的过期override。`python3 -m unittest tools.architecture.test_page_observation` 33项通过，`python3 tools/architecture/verify_boundaries.py`通过，`:app:testDebugUnitTest --tests GlobalNodeLayoutVisualizationUseCaseTest`通过，`git diff --check`通过。
- 差异：5个既有文件，`+10/-96`行，无新增文件；源代码净减86行，旧方法/转发/专用渲染状态已实际退役。
- 未验证：交互浮窗的真机权限、触摸、手动清除及窗口排序仍须人工/设备验收，NOT_RUN；本批不声称完成设备验证。
- 下一位置：继续P5独立节点查询与任务策略批次；归档/诊断、OCR/插件兼容及P6事项按原计划处理。B-36/B-50保持KEEP，B-51仍受单文件删除授权边界约束。

## P5 批次 2：OCR typed projection与插件安装入口治理（B-48/B-49）

- 状态：已提交并推送 `d6aa08aaa4d147d3213e958c9c0ceb9c89bb7272`；完整Freedom CI run `47702804012` SUCCESS。
- B-48定向核查：全仓生产路径仅使用`MomoOcrVisualSymbolGuard.reconcileWithTokens`；旧`reconcile`字符串投影只由OcrProtectionTest调用。删除生产包装方法；测试文件加入局部`reconcileText`辅助函数，仍调用唯一生产typed算法的`.text`投影，保留所有原文本正反断言。既有typed-token断言继续验证PLACEHOLDER/UNKNOWN/AMBIGUOUS种类、来源、状态与几何证据。`MomoOcrTextSelector.selectPrimary`仍只有策略测试且整文件删除不在现有授权中，按原检查点精确KEEP/BLOCKED；未删测试或伪称退役，也未改变OCR选择行为。
- B-49定向核查：`OcrPluginInstaller.downloadLatestPluginApk()`与`DEFAULT_PLUGIN_PACKAGE`全项目生产/测试/资源引用仅为各自声明；实际`MainActivity`唯一安装调用使用用户/插件目录确定的`downloadPluginApk(packageName)`。同批删除无消费者的无参wrapper与专用常量；保留HTTPs下载、重定向/大小门限、SHA-256、包名/版本/签名校验、缓存原子替换、系统安装确认、FileProvider及用户授权流程。
- 验证：`:app:testDebugUnitTest --tests OcrProtectionTest`通过；`python3 tools/architecture/verify_boundaries.py`与`git diff --check`通过；检索确认两个旧生产符号无残留。未运行真实网络下载及系统安装/签名设备验收，保持NOT_RUN。
- 差异：3个既有代码/测试文件，`+19/-22`行，无新增文件；删除旧String facade 3行、installer facade/默认包常量2行，保留OCR算法及安装安全链。
- 下一位置：继续P5 NodeSelector和TaskPolicy闭环；随后处理归档、诊断与事件来源、受阻/兼容 KEEP 项，再执行P6集中退化、全量回归、APK构建、最终SHA CI和真机验收清单。

## P5 批次 3：共享节点选择字段谓词、保留双执行合同（B-38）

- 状态：已提交并推送 `7a8c9a5f75725bad21380141993191c62d4be872`；`:core:test`及边界检测通过，其CI run `47703589512`因B-42后续提交触发并发取消；B-42后代CI覆盖本批，结果待定。
- 定向核查：生产短路查找由`NodeTreeIndex`、`NodeLocatorCandidateBuilder`消费；完整逐字段matched/cumulative/near-miss诊断由`NodeSelectorExplainer`消费，经`criteria()`生成。二者遍历、预算、输出与短路/统计语义有意不同，未合并诊断与查询执行器。
- 共享与保护：在既有`NodeSelector`中将所有原子字段比较收敛为单一内联谓词，`matches`仍以原字段顺序`&&`短路；`criteria()`保留原字段标签、顺序、完整逐条件计数和anyOf/noneOf诊断。内联谓词避免增加逐节点函数调用和匹配期对象分配，不改变selector规范、查询预算或结果顺序。
- 测试：新增表驱动合同覆盖所有字段（含新增平台属性、bounds/depth/childCount）以及anyOf/noneOf，逐项比较生产短路路径和诊断谓词结果；既有未捕获/读取失败字段负例、anyOf/noneOf、预算和步骤统计保护保留。`:core:test`通过，`verify_boundaries.py`和`git diff --check`通过。
- 差异：2个既有core文件，源码与测试合计`+203/-118`行；新增1个完整字段等价测试，无新增文件。净行数增加来自唯一谓词定义与全字段回归，不是新增筛选行为；两个生产消费者保持原执行合同。
- 下一位置：B-42归档封存闭环已在工作区完成；随后处理B-37/41/43/44/45与既定KEEP/BLOCKED项，再进入P6。

## P5 批次 4：共享归档ZIP写入底层事实，保留封存与恢复事务（B-42）

- 状态：已提交并推送 `645e9e750d45922d8e9db1b33ee2253c214d5be5`；正常封存及恢复目标测试通过，Freedom CI run `47703660582`正在运行。
- 定向核查：正常`MomoChatSampleArchivePackager.packageVerifiedArchive`和恢复`SessionSampleArchiveRecovery.sealInterruptedDirectory`存在重复逐文件ZipOutputStream遍历/写入及完整性回读；分别由DataStore正常结束路径和启动恢复路径消费。两者生命周期不同，不能合并业务封装。
- 迁移：将唯一ZIP目录遍历/写入事实放入既有`SessionSampleArchiveIntegrity.writeDirectoryZip`。两个owner仍分别负责manifest创建/验证、空间预算、目标/临时ZIP清理、恢复标记/事件、临时ZIP回读、损坏旧档备份、原子替换与rollback、最终回读、源目录及owner marker删除。校验失败或恢复异常时源目录保留合同未变。
- 测试：新增正常`MomoChatSampleArchivePackager`闭环，验证最终ZIP嵌入清单可读回且源目录保留；完整性和恢复样本测试改用共享ZIP writer，篡改负例仍由独立构造损坏ZIP验证。现有中断恢复、活动owner、近期unowned、损坏档备份/回滚、最终校验及失败不清源断言保留。`:app:testDebugUnitTest --tests SessionSampleArchiveIntegrityTest --tests SessionSampleArchiveRecoveryTest`通过，`git diff --check`通过。
- 差异：4个既有文件`+55/-47`行，无新增文件；删除两处重复ZipOutputStream遍历，新增一个共享无状态writer和正常路径回读测试，没有共享任何生命周期状态。
- 下一位置：继续P5任务策略剩余无权威归属的候选裁决与诊断/事件条目，然后进入P6集中退化、全量回归、APK构建、最终SHA CI及真机待验清单。

## P5 批次 5：将筛选导出限制迁入唯一封存导出入口（B-45）

- 状态：实现与定向正负回归已提交 `fd04f2eaedc278bf6fcc3b6f868cd95236d72a9f`；完整CI run `47704131886`因架构源码断言仍指向已退役的`writeSelectedRun`而失败，已修正测试并完成312项architecture unittest；CI修正批次待原子提交、后代完整CI验证。
- 定向核查：`RunIncidentAiExport`为internal object；`writeSelectedRun`仅有3处稳定性测试caller，没有生产或公开外部调用。唯一生产导出owner `writeSealedRun`已含Selection筛选能力。筛选导出原有source封存、run边界和external output限制属于安全合同，必须迁入剩余入口后才能移除wrapper。
- 迁移与退役：`writeSealedRun`对canonical默认输出保留既有常规封存路径；任意筛选或自定义目录必须具有非空Selection、只选源run、sealed diagnostic manifest、输出目录在封存源外且目标尚不存在。移除旧`writeSelectedRun` wrapper，无引入第二导出器；`Selection`匹配和单一导出实现保留。
- 测试：3处wrapper正例迁移到唯一`writeSealedRun`并继续验证筛选指针、canonical incident/timeline/文件bytes不变、外置引用准确；新增guard负例覆盖空筛选、跨run、unsealed source、源内输出、已存在目标。`:app:testDebugUnitTest --tests D02RIncidentExportTest --tests RunIncidentAiExportSelectionTest`通过，`git diff --check`通过。
- 差异：2个既有文件，`+59/-38`行，无新增文件；移除旧wrapper及重复校验实现，唯一入口承担原安全合同。
- CI根因修复：`tools/architecture/test_observability.py`原断言要求旧wrapper存在，与本批受测退役冲突；现改为断言唯一`writeSealedRun`承接封存源、非空筛选、源外输出和目标未存在保护，并断言旧wrapper缺席。`tools/architecture/test_ai_boundaries.py`同步将B-37接口合同收敛为实际消费的context/model合同、校验旧准入/感知/恢复伪中心不存在并验证集中上下文声明，未弱化架构门禁。
- 下一位置：继续P5 B-37、B-41/B-43/B-44及其他可合法收敛项；随后P6集中退化、完整回归、APK构建、最终SHA CI与真机验收清单。

## P5 批次 6：退役未接线TaskPolicy准入/感知/恢复伪合同（B-37）

- 状态：本地实现与定向回归完成，待原子提交、推送及后代完整CI。
- 定向核查：`TaskPolicy`生产消费者仅取`contextPolicy`/`modelContract`；注册表和`AiReplyDraftCoordinator`均未调用`evaluateTrigger/perceptionConfig/recoveryDirective`。对应`TaskTriggerEvidence/TaskPerceptionConfig/TaskFailure/TaskRecoveryDirective`仅存在于声明、静态默认值及人工构造的自测policy。真实准入由task coordinator/租约owner完成，读取budget由runtime/port执行，恢复与发送结果由recovery transaction/发送确认owner完成。
- 退役与复用：删除接口未接线方法、DTO/enum和仅服务这些方法的触发/感知/恢复默认算法；保留并集中已有`ContextPolicy`两个scope default，私聊/招呼策略仍只声明实际消费的context/model合同，未接入新准入或恢复owner。注册器对未知任务仍返回null。
- 测试迁移证据：保留`AiReplyBusinessPoliciesTest`和`AiReplyPolicyRegistryTest`对真实上下文/模型合同、精确task ID的正负保护；`PrivateMessagesTaskControllerTest.privateMessageTaskRequiresAnExplicitLeaseAndCanReleaseIt`与`staleRunCannotReuseOrClaimPrivateMessageTaskLease`验证真实租约；`AiReplyDecisionAndDraftProtectionTest.recoveredUnconfirmedOrUnknownSendNeverRewritesAfterRuntimeRecreation`、`PrivateMessagesGoldenClosureTest.staleModelCallbackAfterRunResetNeverWritesOrCreatesRetryProof`与`MomoSayHiRunGenerationGuardTest.stoppingRunMakesAllPendingOldCallbacksStale`验证UNKNOWN不重写、旧回调失效且不重放。删除的人工mock policy只测其自定义实现，不赋予生产owner新职责。
- 验证：`:business:test --tests AiReplyBusinessPoliciesTest --tests AiReplyPolicyRegistryTest --tests PrivateMessagesTaskControllerTest`通过；两个指定business旧回调/UNKNOWN发送用例通过；`:app:testDebugUnitTest --tests MomoSayHiRunGenerationGuardTest`通过；全架构 unittest 312项通过。
- 差异：5个既有business文件，`+11/-188`行，无新增文件。实际生产仅收敛为已有context/model declarations；旧触发/恢复测试重复由权威owner合同覆盖。
- 下一位置：P5 B-41残余string producers因缺失producer-owned eventType/level/cycle contract而记录为受限项；B-43无canonical-run sample fallback为合法独立采集证据KEEP，B-44窗口-only诊断取证已有same-run/task/window/generation/time确认与只读取证，B-39各索引/交互视图KEEP；随后P6集中退化、全量回归、APK构建、最终SHA CI与设备待验收。

## P5 尚存条目处置状态（不伪报关闭）

- **B-37 已提交范围见上批。** 生产registry/context/model有效合同仍在；不存在引用的人工trigger/perception/recovery算法与DTO已退出，不替换任何实际runtime owner。
- **B-41 BLOCKED：** `RunDiagnosticsManager.recordLogWithOrigin` / `RunLogBudgetPolicy.toEvent`依赖自由文本推断eventType、component、level、category、reason/result；其消费者包括`MonitorStore.addLog`、`AppCompositionRoot.recordCycleLog`及AI context legacy string callback。当前`InputOriginClassifier`、`TouchInteractionMonitor`和部分模型/状态producer的接口只提供`String`，并不携带producer-owned event type/level/decision origin。仅将字符串包入统一固定`RunDiagnosticInput`会丢失现有警告/错误等级及来源语义；按文案重建分类又会保留旧重复推断。需Chat确认producer typed event的规范字段/level映射、run/cycle绑定方式及legacy UI展示/历史兼容的迁移范围。保留现有兼容API、原schema和所有事件；阻塞仅限其余producer迁移/旧分类退役，不影响P6或已typed producer。
- **B-43 KEEP：** `MomoChatSessionSampleStore.beginRun`允许没有canonical diagnosticRunId的独立采集，`recordRuntimeLog`只在该有效sample且无canonical run ID时向该样本fallback；配对canonical run时拒绝重复写入。删除会使无诊断运行样本丢失其运行证据；JSON/TXT/XML历史节点树仍有各自导出合同，不以ZIP内新树格式替代。未改。
- **B-44 KEEP/REUSE：** 现有`hasWindowOnlyTriggerEvidence`要求producer-declared typed trigger、请求代次、真实目标包、window ID、相等page/window generation及具体获批触发类型；`AppCompositionRoot`只在该evidence有效时容忍Activity缺失，并再确认run/task/当前窗口/代次/请求时限及回调上下文。仅只读取证，无动作/页面授权；旧负例继续保护错窗、换代、错action/task、缺producer evidence与UNKNOWN结果。无需重复实现。
- **B-39 KEEP**各自单窗查询索引、多窗几何命中、层级树/UI隐藏路径；行为规则不等价，无整体替换。**B-36 KEEP/BLOCKED**既有AIDL/Manifest外部宿主兼容，缺版本支持/停用授权。**B-50 KEEP**升级配置/URI/codec合同。**B-51 BLOCKED**六个drawable的整文件删除门禁未获授权，保持资源和架构负例。**B-48 `MomoOcrTextSelector.kt`整文件删除仍BLOCKED**；不以方法级候选越过整文件授权。

## P6 集中退化、完整回归与最终交付（LOCAL_PASS；P6_SHA_CI_PASS）

- 施工基线：仓库 `ttiaogou/FRDM`，分支 `PP-DEV`，P5-B37 提交 `7a4be5faa41de0aba2573983df3e607a9e80cf82`；P6 不改生产实现，只补齐一项既有安全测试的观察式身份采集夹具，并修正已退役 B-37 合同对应的业务证据索引。工作区未包含故障注入变更。
- B-04 用例 `AiReplyObservationRuntimeTest.r04aSelectedPrivateStartupCannotClaimAnUnownedDetailPage` 原夹具未启用 `observedDetailIdentityEnabled`，使测试未进入该项观察式详情准入链；现启用该既有 adapter 能力后基线通过。临时将 `AiReplyObservationRuntime.kt` 中 `eligible` 父租约/恢复交接前置改成无条件 true，用例在无租约断言处失败；源文件已回读恢复。
- CI run `47705101008`（SHA `7a4be5faa41de0aba2573983df3e607a9e80cf82`）架构门禁、Gesture/Core测试、模块测试命令及 OCR/Freedom APK 构建均通过；Group 3 仅因业务证据文件仍要求已退役的 `TaskPolicyContractTest` 和两个仅测试手工 mock policy 的旧方法而失败。现清除这三个过期用例映射，保留真实 `AiReplyBusinessPoliciesTest`、`AiReplyPolicyRegistryTest`、`PrivateMessagesTaskControllerTest`、发送 UNKNOWN/旧回调/运行代次保护场景；未删测试、未改断言、未改验证脚本。B-37 原生产合同仍按前批记录 REMOVED。
- 集中临时退化注入（每次只在本地改动，失败后恢复原文件；没有注入代码进入提交）：
  1. B-04 移除详情准入的父租约/恢复交接条件 → `r04aSelectedPrivateStartupCannotClaimAnUnownedDetailPage` FAIL（租约断言）。
  2. Nearby 在 BACK 派发后提前记录 `NEARBY_RETURN_CONFIRMED` → `BrowseGoldenClosureTest.nearbyReturnAdmissionIsNotExecutionOrDestination` FAIL（目的地尚未确认时确认数必须为0）。
  3. Feed Return 去掉连续位置稳定条件 → `FeedReturnVerificationPolicyTest.oneMatchingSampleWaitsUntilConsecutiveStabilityIsConfirmed` FAIL。
  4. 绕过 gesture 派发前 `isDispatchTargetCurrent` → `GestureRuntimeProtectionTest.delayedBusinessTargetRevalidationRejectsBeforeDispatchAndReleasesFifo` FAIL。
  5. 同时移除 task lease 即时复核及 `withCurrentLease` 派发临界区 → `GestureRuntimeProtectionTest.queuedGestureIsRejectedWhenItsTaskLeaseIsTransferredBeforeDispatch` FAIL；只移除后一项时先前复核仍能阻断，证明存在分层保护。
  6. 放宽分段回执ID唯一性 → `PrivateMessagesGoldenClosureTest.recoveredDuplicateReceiptGroupCannotConfirmOriginalVisit` FAIL。
  7. 将 gesture `DEFERRED` 的事实改成 `COMPLETED` → `GestureExecutionCoordinatorTest.unknownHoldDuringPredispatchDelayRejectsStaleCommandBeforeNewRunCanWrite` FAIL。
  8. 让身份采集结果为 `IDENTITY_RETRYABLE` 时写入永久平台ID缓存 → `MomoIdentityProfileRecoveryTest.originalRowReturnReceiptIsIndependentOfIdentityResultAndCannotBeConsumedByAnotherRow` FAIL。
  9. 让真实触摸不再使 feed recovery 样本无效 → `AccountBrowseManualRecoveryTest.freshUnknownAndActualTouchStillInvalidateSamplesInCoalescedRecovery` FAIL。
  10. 在 `TaskPolicy` 恢复旧 `evaluateTrigger()` 接口 → `python3 -m unittest tools.architecture.test_ai_boundaries` FAIL。
- P6 当前实际差异：3个既有文件，`+24/-9`行，无新增/删除文件；生产源码零改动。内容仅为既有观察式准入测试夹具启用、B-37过期行为证据映射退役与本检查点。
- 故障注入恢复后的完整本地命令通过：`gradle :business:test :core:test :gesture-core:test :gesture-runtime:test :app:testDebugUnitTest :ocr-plugin:testDebugUnitTest :app:assembleDebug :ocr-plugin:assembleDebug --no-daemon`，BUILD SUCCESSFUL，146 tasks。`verify_business_results.py` PASS（290份当前报告、13组能力）；architecture unittest PASS（312）；`verify_boundaries.py` PASS（18条既有 advisory）；`git diff --check` PASS。两项 debug APK：Freedom SHA-256 `de680ca68436477e40036619d79a6fed3c79a038b2a139dad140cf86db488304`；OCR plugin SHA-256 `514f13ac884195de605e0e10525082db0d42e9e97dcd1ff5c86295aef48b14b5`。
- P6提交 `566c9c51244864ddac85cfc6dfddbde8522e4173` 的 Freedom CI `47707620117` 完整 SUCCESS：架构/动作安全/资源、全部模块测试、Gesture Core 与业务证据门禁、Freedom/OCR APK 构建及适用签名检查均通过；CodeQL与发布因workflow条件跳过。旧 SHA 的 Group 3 失败已由上列证据映射修正。真机验证 `NOT_RUN`：Momo 页面实际节点/权限/转场及设备手势、撤权后 Android 连续指针释放、系统 OCR 安装/签名/网络、浮窗权限和真实触摸回执。
- 未核销范围继续有效：B-10/B-11(X02)/B-18/B-29 按既有证据/授权冲突记录；B-41 仍缺 producer-owned event type/level/cycle 合同裁决；B-36、B-48 选择器整文件、B-51 资源整文件删除仍受既有兼容或整文件授权门禁；B-39/B-43/B-44/B-50 按前批 KEEP/REUSE 处置。无真机、外部兼容授权或文档缺口未被本地测试与 CI 核销。
- 最终回读：本地与远端 `PP-DEV` 均为 `566c9c51244864ddac85cfc6dfddbde8522e4173`，工作区干净；三项变更已从目标分支回读，JSON可解析、检查点UTF-8完整。P6代码/证据最终SHA CI已通过；本段本次结果回写提交后仍需跟踪其CI，不把本地或父提交CI当作新SHA证据。

## HTA-R1 — A-03 / B-06（返工实施，CI_PENDING；未核销）

- 基线：PP-DEV `e0af8ead2c12dad95385b24ce7779112f3364e8a`；原基线 CI 47708013632 成功。已阅读 AGENTS.md、适用规则与治理文件；本次仅修改 R1 直接相关文件，不修改规则、指纹算法、手势算法/参数、默认配置或其他返工批次。
- A-03：撤除 UNKNOWN/NON_CHAT 即归属的旧推断；同根复用既有 BrowsePageEvidence，由 AccountBrowseRuntime 的阶段、真实卡片回执/当前 visit、地点关联及原导航恢复路径提供正向证明。UNCLASSIFIED 保留既有父租约但不确认子页；RunSessionCoordinator 的只读保持、正式接纳及原写权机制不变。
- B-06：删除命令 ID 非空及私聊搜索前缀的正向空 Activity 授权；现有父租约与实际 pending command/visit、当前窗口及结构证据共同确认，统一安全检查成功后才投影 transactionChildWindowConfirmed。保留附近、相册/发送、评论、个人访问的实际事务与目标校验，以及原全局写权、遮挡、窗口/代次校验。地点返回继续消费原关联窗口证据。R2 的普通读取/身份与恢复门禁未提前修改。
- 测试：在既有 MomoPageObservationProtectionTest、BrowseGoldenClosureTest、PrivateMessagesGoldenClosureTest 中覆盖未知、误归属、正向实际子页、错误代次、伪命令、过期命令和遮挡；更新旧架构结构断言以检验新 owner 证据，不删测试文件。本环境只有 GitHub 授权接口，无完整本地 Gradle 工作区；远端 CI、实际 Android 连续派发及真机回归待验，不记录为通过，不正式核销。
- R1 首轮 CI [47744739714](https://github.com/ttiaogou/FRDM/actions/runs/47744739714) FAILURE：架构 311/312，唯一失败为 A05 的 test_private_detail_search_settle_rejection_releases_only_its_request_and_recovers；动作安全及业务闭环组 SUCCESS，后续构建跳过。根因为 R1 将手势结果接线从 lambda 改为 GestureExecutionListener.onResult 后遗漏该用例的旧文本定位。修复仅在既有 test_lifecycle_recovery.py 中显式定位实际 listener/onResult，限定回调范围；原六项恢复断言、去除恢复交接的独立负向退化断言均保留，新增定位唯一性及边界存在断言。按现行源码复核正向和去除恢复调用负向均符合预期（非完整 unittest/Gradle 执行）；生产源码不改，修复提交 CI_PENDING，设备 NOT_RUN，未核销。

## HTA-R2 — B-01 / B-02 / B-21（返工实施，CI_PENDING；未核销）

- 基线 PP-DEV `3088d1903274a5e326689d31c3258a221e585c2c`，R1 修复 CI [47745265124](https://github.com/ttiaogou/FRDM/actions/runs/47745265124) SUCCESS；R1 工程门禁通过，真机仍 NOT_RUN。已阅读 AGENTS.md、适用分片、专项方案及治理台账。
- B-01：核查 R1 HEAD 的11处 AndroidRecoveryExecutionGate.assess。原1666恢复准入、1993招呼主列表首次准入、4158/4218真实列表检查点恢复分支、9822拒绝/冲突返回、10100已确认返回的异常重试、10985/11013不可读延期/历史安全返还保留；普通已持有父租约的观察式详情接纳不再执行恢复准入/重新 claim，普通已确认详情读取、身份准备与正常观察式返回移除恢复门禁（原4433/4489/10234）。原平台最终派发安全、发送证据及真正恢复双样本不变。
- B-02：已选未读 OPENING_SESSION 未具备 composer 时，接既有隔离结构搜索；已绑定、观察式访问用当前消息区窗口+会话键+真实父租约，不使用完整 composer/surface 绑定。Momo 实际 resolveChatDetailSearchSwipeViewport 退役 composer 必须存在的判断，但存在的 composer 必须仍属同一窗口；保留实时结构、标题、窗口、唯一可滚列表、遮挡及安全范围。普通消息批次回调不接受 composer 缺失的私聊数据；历史、未决发送及 OCR/模型/发送严格门禁原样保留。标题完全缺失或页指纹不成立仍不放行：缺可靠同联系人证据，原 reader/fingerprint 合同未获修改授权；明确留项，不冒充闭环。
- B-21：观察式详情双样本使用本次真实消息区及会话证据，允许已确认详情暂缺输入框。身份捕获继续复用原 ObservedPrivateChatIdentityTarget/Adapter/真实 profile return；空 surface 只是准备态，真实 ID 和返回可先确认，完整 surface 在同一会话窗口新鲜出现后才接续业务；错误窗口、错会话、旧代次、截断扫描及冷启动仍拒绝，身份冲突仍需安全返回，不降低发送绑定。历史手动详情仍需完整绑定证据，历史键只在双样本/真实准入完成后赋值，不改持久化及遍历规则。
- 在既有 PrivateMessagesGoldenClosureTest 增加同一黄金搜索场景的无输入框变体、完整父租约普通观察式无输入框采集/返回后等完整绑定才业务接纳变体、错窗/标题等负例；原测试仍执行。迁移现有 A05 定位与安全断言至实际新证据链。无新增/删除文件；不改 AGENTS、指纹算法、手势算法/参数/默认配置。未独立运行完整 Gradle/架构 unittest，远端 CI_PENDING；Android 实际页面指纹、头像采集/返回、空输入框及设备行为 NOT_RUN。未核销；下一批 R3 在工程门禁通过后进行。

## HTA-R3 — A-04 / B-34（返工实施，CI_PENDING；未核销）

- 基线 PP-DEV `09415318b41b4bf3dc574c9dfddf268b0fb9b89f`；R2 CI [47746982627](https://github.com/ttiaogou/FRDM/actions/runs/47746982627) SUCCESS，R2 真机 NOT_RUN；标题完全缺失的可靠身份留项保持。
- A-04：共享 dispatchBrowseReturn 对缺目标、预约失败、NOT_DISPATCHED 统一交原 Runtime 单待办步骤与 RecoveryScheduler.readOnlyRetryDelayMs 的 500/1000/2000/5000/10000/30000ms 有界退避；保留原 visit、列表位置和阶段，未派发不进入目的页验证、不消耗派发次数、不刷新返回验证期限。实际返回结果或合法阶段转换重置退避；仍重新读取页面及实时定位返回组件，不重放原命令。原返回位置双样本与正常读取、节律不动。
- B-34：动作关联 kind 与显示 label 同次写入原 session；触摸同期事实使用布尔值，证据 kind 使用 enum，原日志 category 由 kind.name 投影。原 ledger 确证与真实触摸/明确外部来源/未确证重叠分开，局部关联、启动布局、图片阶段不能覆盖需要安全复核的输入；未知不升级为 SELF_INJECTED。删除原 contains 文案控制及 category 字符串控制，未新增授权中心或恢复事务。
- 在既有 BrowseGoldenClosureTest、MomoBrowsePageEvidenceProtectionTest 及 A05 检测扩充退避、同 visit、命令新鲜性、文案改名、实际来源及重叠负例。未新增或删除文件；手势算法、参数、页面指纹、默认配置、规范和其他批次不改。仅远端 GitHub 接口，无本地完整 Gradle 环境，静态定向复核后提交；本批 CI_PENDING，真机 NOT_RUN，不核销。B-10 等 R4 项及 B-36 独立复核不提前施工。
- R3 首轮 CI [47750545221](https://github.com/ttiaogou/FRDM/actions/runs/47750545221) FAILURE：架构、Freedom/OCR debug APK 构建 SUCCESS；业务组 7 项失败（1 项详情启动布局分类，6 项正文/评论读取或返回）。根因：旧 AndroidAccessibilityEventPipeline 仅给 VIEW_CLICKED 补 inputOriginDecision；滚动仍为 null，R3 严格的未分类安全复核将正常滚动误送恢复。修复同一 pipeline 既有 classifier 的 VIEW_SCROLLED producer 接线，保持 AI、去重、统一入口、来源算法和安全复核不变。既有 B03 Android/业务夹具用真实 InputOriginClassifier 补齐生产输入契约，未伪造 SELF_INJECTED；保留原阅读屏数、节律、返回和启动/晚期分类断言，新增真实 pipeline ledger/错窗/无账本以及未分类/同期触摸负例。不改变断言期望或业务算法。基线 `a2bc80d8a7cf6f744652561ea03b376f17349518`；修复 CI_PENDING，真机 NOT_RUN，未核销。
- R3 第二轮 CI [47751370947](https://github.com/ttiaogou/FRDM/actions/runs/47751370947) FAILURE：架构、Freedom/OCR debug APK 构建 SUCCESS；app:testDebugUnitTest 已执行且日志未报测试失败；唯一失败任务 business:compileTestKotlin，BrowseGoldenClosureTest.kt 同一函数的 origin 文案字符串与 InputOriginDecision 局部变量重名（1826/1836）。仅将后者改为 earlyOriginDecision 并同步两处引用；原断言内容、数量及全部生产代码不变。静态核对该函数局部声明唯一、差异限于变量改名与治理记录。基线 `bce77459a3c75208170519c2a5646976eff42b5a`；第三轮 CI_PENDING，完整 business 测试及真机仍待验，未核销。

## HTA-R4 — B-10 / B-11 / B-18 / B-29 / B-41（分项处置；CI_PENDING）

- 基线 PP-DEV `2cafc4e85d38aea25c5716d73fd9b9fb3e307aed`；R3 最终 CI [47752739020](https://github.com/ttiaogou/FRDM/actions/runs/47752739020) SUCCESS，设备 NOT_RUN。
- B-10 KEEP/RETAINED：当前 PersonalVisit.owns 与 plan/reserve/submitPersonalVisitAction 各异步时点的 lease/window/真实动作核验复用原 PersonalDynamicVisit。不同 Activity 的同窗代次缺合法资料→动态转场与错误同窗负例；不得删除 Activity 约束或重建执行器。证据缺口单列，非已核销。
- B-11 OPEN/X02：submitVerifiedProfileBackNavigation 的 dialog.h 分支仍使用既有系统 BACK；02/04 明令不得用系统操作替代物理组件；inspectProfileReturnSource 证据仅证明弹窗和资料源窗安全，未证明当前弹窗自身安全关闭组件。原例外是冲突遗留，不是授权；禁止扩展，等待精确节点树/返回结果或正式规则裁决。本批未改该分支。
- B-18 OPEN：AndroidAccessibilityGateway.performNodeAction 先普通 READY，MomoGesturePageReadinessInspector 识别 blockingOverlay 即拒绝普通手势，故已验证局部关闭仍可能自锁。AccountBrowsePopupExecutor 现有非敏感判断、明确物理目标、NOT_DISPATCHED 后同签名/窗口/边界复验及未知禁止重放均保留；现行04不授权扩大 ACTION_DISMISS、通用 READY 绕过或新独立授权。待确证局部关闭的精确 command/窗口/安全扫描合同；未宣称故障已修。
- B-29 LIMITATION：MomoDynamicDetailFingerprintPolicy.videoMatchedPath 仍消费 videoActivityMatches；原合法结构、媒体父详情及业务授权保持。缺真正视频/资料/招呼转场结构证据与指纹修改授权；不改变指纹和媒体判定，不以单组件替代页面身份。
- B-41 第一条现行 producer 实际迁移：TouchInteractionMonitor 的 START/END/END_UNPAIRED、SUMMARY/RESET 从 String callback 改为 RunDiagnosticInput，AppCompositionRoot 直接接 addDiagnosticLog，原 MonitorStoreRepository/recordInput/recordTypedInput 与统一 ZIP 沿用；无第二日志入口。原 UNKNOWN 触摸边界 WARN、INPUT、WARNING_OR_UNCERTAIN 与截图 triggerLevel 保留，摘要/复位 INFO，服务生命周期摘要由调用方显式指定 LIFECYCLE。明确 producer-owned reason、eventType、component 形成稳定签名（历史推断的时间前缀不继续复制）；不推断物理人类输入，不补造任务或 Activity。原显示文案/计数保持；既有 InputEventObservationTest 新增严重级别/触发等效、签名文案独立、配对计数与复位保护。其余 InputOriginClassifier、模型/状态及 cycle-bound legacy String producer 尚未全部迁移；原 toEvent 及历史 schema v1 保留，不能删除仍有生产消费者的兼容入口。真实导出与事故连续计量仍待验。
- 本批仅实际实施 B-41 上述一个 producer 的切流及五项处置登记；不改手势算法/参数、指纹、规范、默认配置、发送门禁，无新增/删除文件。仅远端 GitHub 接口，无本地完整 Gradle；CI_PENDING、设备 NOT_RUN；不把保留/冲突/部分迁移标记为核销，不提前进入 R5。

## HTA-R5 — B-48 / B-51（实际退役；CI_PENDING）

- 基线 PP-DEV `18c5bccaed8353042a24f7dfbc4aa840aa9d63c4`；R4 CI [47753644120](https://github.com/ttiaogou/FRDM/actions/runs/47753644120) SUCCESS；真机 NOT_RUN。用户此前明确批准 B-48 选择器及专属冗余测试、B-51 六个旧浮窗 XML 的整文件退役。仅此七个生产文件属授权删除范围。
- 引用证据：继承 P5/P6 已完成反查（本检查点原 B-48—51、B51、P5 退役和冻结清单记录），以 P6 `566c9c51244864ddac85cfc6dfddbde8522e4173` 与本 HEAD 的非文档 Git tree blob 差异逐项核对 21 个变更文件：选择器/旧资源/动态名称无新运行时引用，仅 test_lifecycle_recovery.py 原负向断言。当前六资源、选择器 SHA 与历史冻结清单相同；当前 manifest、styles/strings、菜单工厂、FreedomUi、app Gradle/debug shrink 规则及插件/gesture manifest 均已定向读回：无旧资源引用、别名或动态装载，getIdentifier 仅 Android alertTitle，现行菜单仍使用 visualizer/export。无本地完整仓库，未冒充本轮全仓重新扫描；使用原固定基线反查和完整变更范围增量验证。
- B-48 RETIRE：删除 `app/src/main/java/com/freedom/adapters/social/momo/MomoOcrTextSelector.kt`（internal selectPrimary，旧双识别器中文优先/Latin fallback）。现行 MomoChatMessageOcrProcessor.recognizeCrop 仅一次多语言 recognize，使用 reconcileWithTokens 后将完整输出写入既有 primary 字段，legacy latin 字段空；旧 reconcile 字符串包装此前已退役，本批不重复改。唯一剩余测试调用为 `OcrProtectionTest.kt` 中 MomoOcrTextSelectorTest 两个专属用例（chineseResultIsNeverPollutedByUnalignedLatinTokens、latinIsUsedOnlyWhenChineseRecognizerReturnsNoText）；删除该无生产调用的孤立测试类及 business_capability_evidence.json 中两处对应注册/方法映射。不删除测试文件，不改剩余断言，保留真实多语言/Token、视觉证据、质量、原识别结果和历史字段。
- B-51 RETIRE：删除 `app/src/main/res/drawable/ic_floating_capture.xml`、`ic_floating_clear.xml`、`ic_floating_close.xml`、`ic_floating_hierarchy.xml`、`ic_floating_logs.xml`、`ic_floating_more.xml`（同目录）。保留现行 visualizer/export/launcher 与两个实际菜单入口、人工节点检查、统一导出；原 test_observability.py、test_lifecycle_recovery.py 菜单负例保持不变。pp_r00_freeze.json 是历史固定基线证据，不重写历史文件身份。
- 实际退役七文件（生产 Kotlin 1、XML 6，合计 3451 bytes）；仅修改既有 OCR 测试文件、业务证据 JSON、三份治理记录。未新增文件、未改规范/指纹/手势/默认配置、未修改其他兼容链。B-48/B-51 工程门禁待本提交 CI；设备、真实菜单和 OCR 安装/识别验收 NOT_RUN。R4 其他证据/授权限制及 B-41 残余生产者继续保留原处置；R6 反向核验、集中退化/交付检查待执行，B-36 单列。

## HTA-R6 — 最终反向复审与集中防退化（PARTIAL；CI_PENDING）

- 固定返工起点 `e0af8ead2c12dad95385b24ce7779112f3364e8a` 至 R5 基线 `4b08047f66cb0ee5a65b4e1c517e2ebc817f2c77`：远端 compare ahead=8、behind=0、34 个变更文件、+1148/-563 行；无新增文件，删除仅专项授权的 1 Kotlin/6 XML。两端完整 Git tree（truncated=false）生产 src/main Kotlin 436→435 文件，6,203,694→6,224,259 bytes（净+20,565）；生产 Kotlin diff +633/-361 行，净+272。增量主要为真实子事务证据、命令绑定、私聊准备态分离、回执与退避、结构化来源及观测；非纯删减专项。未修改 AGENTS/规范分片、指纹策略文件、gesture 模块生产代码或 Gradle 配置。
- 最新 R5 [CI 47754815612](https://github.com/ttiaogou/FRDM/actions/runs/47754815612) SUCCESS：从实际 job 日志核实 Group 1 312 tests OK；Groups 2–3 六模块 Gradle BUILD SUCCESSFUL，BUSINESS_CAPABILITY_EVIDENCE_PASSED 289 current-run reports、13 capability groups；Freedom/OCR 两 debug APK 构建及 FREEDOM_DEV_APK_SIGNING_VERIFIED 通过。CodeQL、Publish 按 workflow 条件 SKIPPED，非正式发布。此前 R1 47745265124、R2 47746982627、R3 47752739020、R4 47753644120 通过记录均保留。
- 反向核验（定向当前 HEAD + 完整 diff/树，非再做八轮全仓语义审计）：A-03/B-06 消费实际 browsePageOwner/privateSearchCommandOwner 及原运行时 owner，旧 ownedBrowseDetailCommandConfirmed 不在 adapter/inspector；B-01/B-02/B-21 的普通观察式详情与真实恢复分离，AndroidRecoveryExecutionGate.assess 当前保留8处，观察式源/完整绑定与 strict send 合同分开；A-04 共用返回入口三条非派发路径进入 scheduleDeferredReturnRecheck，实际回执才进入 terminal，现有 AccountBrowseScheduler 单待办；B-34 原 programmaticActionLabel.contains/category 字符串控制已退役，滚动/点击 producer 有分类后传递；B-41 TouchInteractionMonitor 已直接接 addDiagnosticLog，其他 String producer 仍在；B-48/B-51 七文件确实不在当前树，专属 selector 测试和证据映射已退出，原菜单负例保留。历史冻结清单不重写。
- 本批补强原 A05 `test_unattributedScrollRecoveryDoesNotSynthesizeTouchEndOrRepeatPreparation`：对真实 pipeline 源码做两个内存退化——恢复 click-only 分类、fallback 改回 raw normalizedEvent；两者必须被同一 producer→consumer 检查拒绝。对当前 HEAD 用等价字符串谓词现场复核 1 正 2 负结果符合预期；正式 Python unittest 仍由本次 CI 执行。原 B03 `undispatchedReturnUsesSharedBackoffAndKeepsTheVisitUntilActualReturn` 扩展 WAIT_FOR_LIST_RETURN 两个退避周期各20次普通 coalesced event，断言原 callback 不被替换、500/1000ms 与原 visit/列表位置保留；防止普通观察把退避重置为300ms。不新增测试用例/文件，不修改已有预期和生产代码。
- 原 P6 10 个集中退化注入证据仍属于当时 SHA，不计为本轮重新执行；本环境无法通过 git 取得工作区（github.com DNS 不可达），没有完整 Gradle/Android SDK，因此本轮 Kotlin 实际退化执行 NOT_RUN，正式 R6 CI_PENDING。当前两处增强需在新 SHA CI 验证后才记工程门禁通过；不使用旧 CI 冒充新 SHA，不新增临时远端分支或变更正式 workflow。真机全部 NOT_RUN，正式核销不成立。
- 剩余明确未核销：B-10 同窗不同 Activity 真实导航证据；B-11 X02 安全关闭目标/系统BACK规则冲突；B-18 普通 READY 弹窗关闭自锁及 ACTION_DISMISS 规则；B-29 真实媒体/资料/招呼转场证据及指纹授权；B-41 剩余 producer 类型/级别/cycle 迁移和统一 ZIP 设备验证；B-02/B-21 标题完全缺失无可靠身份的安全留项；B-36 OCR 双 IPC 外部兼容单独复核。R6 不将这些留项改成 CLOSED，不重复已通过的施工，下一阶段按独立 B-36 与剩余实际证据/授权处理。

## HTA-B-36 — OCR 单 IPC 实际退役（CI_PENDING）

- 基线 PP-DEV `d4032072c229c30b17eac90a3e22b379a5041bc2`；R6 CI [47756052346](https://github.com/ttiaogou/FRDM/actions/runs/47756052346) SUCCESS。用户明确“最终只保留一套 IPC 协议”，本批按单协议目标一次退役旧宿主/插件协议（旧 JSON IPC 停止支持），不要求修改识别算法、默认参数、签名权限或模型数据。
- 证据：现行 MomoChatMessageOcrProcessor → OcrManager → OcrPluginHost → 共享 IOcrPlugin → autoJsBinder → recognizeBitmap；MainActivity 发现/选择亦使用 OcrPluginHost。默认分支 code search 仅有旧客户端自身、两份 AIDL、服务端旧 Binder、检测/历史冻结及同名 UI 方法；固定 PP-DEV 核对 OCR 入口、全部插件 Kotlin 源码/唯一插件测试、相关 Manifest/Gradle、现行 OCR 测试与直接检测。默认分支搜索不冒充 PP-DEV 全仓扫描；本批现行架构 guard 对固定 checkout 全生产 Kotlin graph、旧 AIDL 和注册反查，编译与 CI 验证仍待执行。
- 整文件退役（3个）：app/src/main/java/com/freedom/ocr/PluginManager.kt、app/src/main/aidl/com/freedom/ocr/ipc/IOcrPluginService.aidl、ocr-plugin/src/main/aidl/com/freedom/ocr/ipc/IOcrPluginService.aidl。服务端删除 legacyBinder 全六方法、toLegacyJson、errorPayload、defaultOptions、旧 protocol 常量和专属 JSON imports，移除 Manifest 旧 action。OcrModelManager 删除旧 Binder 专属 ModelStatus/status/cachedSupportedModelIds；不改变 ensureInstalled、catalog、校验或下载行为，refreshSupportedModelIds 不属本次专属旧 IPC 入口，保留。旧模型选择 preferences 读取仍被 recognizeBitmap 消费，KEEP，不删除用户数据，不重置默认模型。
- 唯一 onBind：仅 ACTION_OCR 获得 autoJsBinder；旧、未知、空 action 在生命周期 generation 更新前返回 null。原签名权限、wake、onRebind/onUnbind/onDestroy、engine lock/cleanup/watchdog、共享 IOcrPlugin v1 AIDL/Parcelable、现行 host/installer、recognizeBitmap/detect 及诊断保持。旧 JSON 客户端不得连接新版插件；同一签名的新版主程序/插件配套升级。
- 现有 verify_boundaries.py 去除强制旧文件存在/双 AIDL 相等门禁，转为唯一共享连接、退役符号/旧 AIDL、唯一 action/category、签名权限、拒绝未知 action 检查。既有 A01 test_ocr_plugin_is_not_a_host_gradle_dependency 扩充当前树及恢复旧 AIDL/旧 Binder、跳过 action 判断、恢复旧 action、移除签名权限的负向验证；不删除用例/放宽安全断言。历史 pp_r00_freeze.json 不重写。OCR 架构与设备验收说明同步新合同。
- 仅 PP-DEV 单次原子提交；未新增文件，不更改 AGENTS/规范分片、手势/指纹、默认配置、现行识别结果及共享协议版本。无本地完整 Gradle 工作区，实际 Android Binder/升级兼容、签名拒绝、真实 OCR、完整自动化与 APK 新 SHA CI 均待验；未正式核销，其他 HTA 留项不变。

## HTA-B-41 续批 — 输入来源账本 producer 迁移（CI_PENDING）

- 基线 PP-DEV `cebb5bfdbd9470caa7d072a476587f58c5237adb`。B-36 CI [47758093271](https://github.com/ttiaogou/FRDM/actions/runs/47758093271) 四必需 job SUCCESS（架构、动作/业务、Freedom及OCR APK），CodeQL/Publish SKIPPED；读取时 workflow 汇总仍 in_progress，不冒称汇总已完成。
- 仅迁移已登记 B-41 的 InputOriginClassifier：原 String callback 改 RunDiagnosticInput；登记、settle、导航 ATTACHED/INTERMEDIATE/UNMATCHED/AMBIGUOUS、DESTINATION_OBSERVED、EXPECTED_REGISTERED/REJECTED 和 dispatch REJECTED 原分支直接产生 typed event；AppCompositionRoot 直接接既有 addDiagnosticLog。原日志文案、动作账本、时序、坐标、来源归因、导航票据、安全授权完全不变。实际 actionId、窗口、包、Activity、代次由原事实提供；未确认 actor/task/cycle 不补造。没有第二存储/导出入口。
- 显式语义：REGISTERED 和 DESTINATION_OBSERVED 缺 Activity 时保留 WARN，其余正常账本登记/结算、归因歧义/未匹配、原已知拒绝 reason 为 INFO；这些是归因/派发事实，不是独立 runtime 故障。原真实 AndroidGestureDispatcher 六个 reject reason 和 AndroidAccessibilityGateway PLATFORM_BACK_REJECTED 均核对为 legacy INFO；不从任意元数据字符串推断 severity。真实业务派发失败/异常的其他 producer 不改，未移除历史 UNMATCHED 例外或 legacy toEvent。类别保留原正常文案的 LIFECYCLE/INPUT/NAVIGATION；缺 Activity WARN 保留原警告触发。签名按 producer eventType/reason 稳定；不保留 timestamp/显示文本的偶然分类。
- 既有 InputEventObservationTest 两个用例增加 typed action/window/page、INFO/category/triggerLevel 对比、actor 不补造和导航关联断言；原归因行为断言不动。无新增/删除文件。当前仅 GitHub 远端接口，未执行本地 Gradle；CI_PENDING、真实 ZIP/事故连续计量 NOT_RUN。该批仅完成一个剩余 producer；仍有模型/状态及 cycle-bound String producer，缺精确级别、事件/因果绑定合同，不把固定 INFO 包装冒充整体迁移。B-10/B-11/B-18/B-29/B-02/B-21 原证据/授权限制不变，不扩范围。
