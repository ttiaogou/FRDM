# BIR-01 S4-R2｜精确迁移与退役映射

基线 PP-DEV 71e9d05033fc70e0fdac104f082c04c5b90eefa6。只读源码与原台账，新增本文件；不修改生产、测试、规范、默认配置。继承 R1 及原 07B-1/02、最终主台账；本文件的当前锚点取代旧行号，但不替代原安全/控制流合同。状态 STATIC_TARGETED / MAPPING_RECORDED / NOT_IMPLEMENTATION_READY；S4-R3 必须补足间接闭包与反证。

R=business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt；A=app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt；F=business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ReceivedGreetingsTaskFlowController.kt；I=business/src/main/kotlin/com/freedom/features/aireply/integration/paired/AiReplyTaskOwnership.kt；W=app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsWorkflow.kt；C=app/src/main/java/com/freedom/app/AppCompositionRoot.kt；V=business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/recovery/ReceivedGreetingsCheckpointVerification.kt。

## 1. 施工闭包约束及成员迁移

现有唯一 F/I/W/V 承接原业务实现；R/A 保留共同主干，C 组合专属 DTO/port/registry/route/hook；不创建第二 lease/read flight/gesture/recovery/scheduler/lock/archive；不传完整 Runtime 或 Adapter 可写状态；新增窄契约仅在原施工授权内。缺 G 无 G 活动操作，未知 ID 不回退 P，第三方 G 页面事实仍应识别且拒写。目标方法名为设计，不冒充当前声明。

| 源及目标 | 签名/捕获与原位退役 |
|---|---|
| R140/172/185/199/207/219/222/233/251/255 → F/V+C | C1026/1078/1104/1110/1129/1135/1177 原 callback 完整签名直接改接；删除 R 专属构造字段及默认 cast。原 default deny、current-only source hash、callback 异常语义保留；不将 G source 误作普通 matcher。 |
| R1062–1317 → F | GreetingChatEvidence/Admission、inspectGreetingChatAdmission(snapshot,requireDetailReady,recoveringOriginalVisit=false):GreetingChatAdmission、compare/reject/ensure/isVerifiedRecovered 原方法整体迁移；共同 run/lease/currentRun/window/identity/title 原只读操作接入；F 现有 GreetingChatBinding/replace/rebind/clear 为唯一权威；原字段/方法退出，不复制。 |
| R896–953 → F | scheduleGreetingModelFailureRecovery(delayMs:Long):Unit；原 F modelFailureLane/scheduler；fresh read, verifyGreetingPreSendModelFailure、defer/clear、原回调；检查原 visit/window/conversation/lease/run、空 composer；只读等待/原延期，不重发。 |
| R963–1055 → F | pendingGreetingDetailReturnBinding、submitGreetingDetailReturn(request: (() -> Boolean, () -> Boolean, (Boolean) -> Unit) -> Boolean,onResult:(Boolean)->Unit):Boolean、completeConfirmedGreetingSend(batch,snapshot):Unit；同一 binding 引用、visit/run/lease、sourceCurrent、AtomicBoolean、同线程 inline/异步 scheduler、异常 false；journal→sample→safe BACK→独立列表确认，不预计数；原位退出。 |
| R1356/1373/10950–10965 → F/原 watcher/V | 原 requestReceivedGreetingsFallbackCheck/Snapshot、scheduleReceivedGreetingsRecoveryRetry(reason:String,purpose:AiReplyPageReadPurpose=FULL_INSPECTION):Unit；V 唯一 retryAttempt，原 readOnlyRetryDelayMs/dispatchOwnedRecoveryRetry/full inspection scheduler 不复制。 |
| R3524起及8745–9264 → I/F | I 原 quota/pairWake、handoff receipt、P suspended checkpoint、route arbitration；F 原自身 admission/begin/return proof；P checkpoint/ledger 仍原 owner。原 observation/snapshot/route/yield/receipt、父任务提供窄证明及暂停/接纳/恢复回调；无 G 不阻塞私聊，不虚假转交。 |
| R1576/748/750/751/1818–1872 → R 共同 | retainReadOnlyNavigationSource 净化原比较快照；共享 quiet generation/task、userInteractionActive、触摸与 UserInteractionEnded；保留 P 实际消费者和原时序，不按招呼名称删除。 |
| A/W profile/card/identity/entry/lifecycle → W+C | W 提供原业务 ownerCurrent、profile scroll、精确 card request、list bypass、position、sample/生命周期 hook；A 保留原统一执行、安全窗口、锁及共用读取；无 G card 仍 fail closed。 |
| A347/3465/3473 与 W2966/2983–2989 → shared/page；A1499–1515 与 W303–304/395–418/4721–4722 → shared navigation | 原双窗口结构识别及共同诊断/节流/signature/reset 回共享 owner；G 和 P 同一实现，W 不再拥有公共取证状态；原隐私/采样/开关/拦截证据不变。 |

## 2. 53项混合主干的当前映射

声明锚点已逐项与源码核对。引用行含词面声明、注释、消费者；非编译器调用图，不是机械删除范围。

| 宿主/旧→现锚 | 符号 | 目标与切线 | 同宿主词面引用行 |
|---|---|---|---|
| R 740→767 | `onModelNoSendTerminal` | 767–802 G binding 四键校验→F.isModelNoSendBindingCurrent；单 scheduler 留R；S+G+P：共同 scheduler/run/lease/pending/重检留原位；G binding 四键及当前访问判定归 Flow；P 校验保留。 | 767 |
| R 776→803 | `onPreSendModelFailure` | 803–839 G failure 验证/延期→F.handlePreSendModelFailure；P 原回调留R；S+G+P：统一回调入口及调度保留；G 当前 binding 校验、失败 lane、延期归 Flow；P 原分支保留。 | 803 |
| R 1360→1387 | `runFullInspection` | 1387 overload 原委托；1391起 G verifier/return hold→F/V，I pairWake；read/classify/trace 留R；S+G+I+P：唯一 read/classify/trace 留共同主干；G checkpoint/return hold/legacy verifier 归专属；I pairWake；P provisional retire；无重复观察。 | 457,458,1384,1387,1388,1391,11014 |
| R 1364→1391 | `runFullInspection` | 1391起同上；按原07B-1；S+G+I+P：唯一 read/classify/trace 留共同主干；G checkpoint/return hold/legacy verifier 归专属；I pairWake；P provisional retire；无重复观察。 | 457,458,1384,1387,1388,1391,11014 |
| R 1563→1590 | `ownedIdentityNavigationTask` | 1595–1600→F.ownedIdentityNavigationTask；共同 veto 与P 保留；S+G+P：共同前置否决留；G pending child 与 binding 校验由父任务提供；P 两类原子访问保持。 | 483,1590,1622,2262,3909,5699 |
| R 1591→1618 | `waitForOwnedIdentityNavigationEvidence` | 1618–1626保留共享等待；不得 UNKNOWN 推进；S：只读不确定页面等待，调用通用 owner，不移除 UNKNOWN 防御。 | 1439,1618 |
| R 1601→1628 | `holdOwnedIdentityNavigationObservation` | 1628–1654保留共同 source 清理/read cancel/退避；S：保留净化 comparison source、取消 refresh/read、退避与诊断；名称中的 Greeting 不代表专属。 | 1625,1628,2265 |
| R 1791→1818 | `onGlobalTouchEvent` | 1818–1872保留共享 quiet；1847–1848 I reset，1849–1851 G hold；S+G+I+P：共享 userInteractionActive、quiet task/generation 与 UserInteractionEnded 不随 G 删除；G return hold 接入、I 双样本失效、P 中断处理分离。 | 1818 |
| R 1890→1917 | `handleInspectionSnapshot` | 1917–3523 按下节 B01–B05/X01–X06 切线，保留共同主干；S+G+I+P：保留共同观察主干；G 准入/详情/card/active decisions/读前/恢复/return 分支迁出；I route arbitration 与双向交接；P 原入口、私聊恢复；以 07B-1/02/主台账原顺序为准。 | 539,1572,1917 |
| R 3875→3907 | `runRegionRefresh` | 3907–3949；3918–3921由F提供未绑定阻断事实；S+G：共同区域读取与 stale fallback 保留；G 未绑定不得 region admission 由业务 gate 提供。 | 460,3907 |
| R 3929→3961 | `persistTaskProgressBeforeExit` | 3961–3992；3977–3980 G checkpoint hook；S+G+P：共享生命周期重入与 recovery 保留；G checkpoint 存储接入；P 原 save；不产生新写权。 | 3958,3961 |
| R 3973→4005 | `reset` | 4005起 G flow/verifier/watch/visit reset、I paired reset；原共用取消与代次不动；S+G+I+P：共享取消、generation、唯一 read/recovery reset 保留；G flow/verifier/watch/visit reset 迁专属；I pair reset；P 保留。 | 211,314,1399,1418,1454,1473,1474,1513,1519,1540,1551,1569,1716,1717,1718,1826,1847,1848,2140,2591,2808,2822,2902,2905,2916,3020,3023,3441,3546,3560,3561,3569,3577,3588,3607,3618,3632,3646,3647,3668,3738,3743,3752,3763,3821,3859,3997,4005,4009,4032,4049,4050,4051,4061,4062,4097,4121,4125,4179,4201,4224,4235,4258,4267,4272,4324,4325,4331,4360,4375,4816,4826,4827,4838,4845,4889,4892,4894,4899,4937,4959,4972,5323,5341,5342,5441,5615,5618,5636,6149,6274,6299,6488,7851,7876,7951,7980,8827,8852,8858,8863,9082,9279,9353,9512,10158,10170,10189,10199,10226,10236,10591,11024 |
| R 4599→4632 | `claimTaskOwnership` | 4632起G claim hook、I P recheck veto；唯一 lease/rollback；S+G+I+P：唯一 lease 及 rollback 保留；G/P 通过各自 controller；I private recheck veto 仅配对有效时保留。 | 2764,3114,3313,4254,4632,5445,9236,9335 |
| R 4633→4666 | `recoveryRouteIdForTask` | 4666 原 route projection；G route registration 断接；S+C：通过既有 route adapter 查询，G 注册可断接；无未知 task 降级。 | 2151,4666,4682 |
| R 4636→4669 | `taskIdForRecoveryRoute` | 4669 G route/id 组合注册，P不动；S+C：保留 P route mapping；G route/id 映射为显式注册断接。 | 2743,4669 |
| R 4641→4674 | `recoveryRouteForTask` | 4674 G adapter registration；未知 null；S+C：共享 route selection 保留；G 具体 adapter 引用移到组合。 | 4667,4674,4955 |
| R 4877→4910 | `requestUnifiedPauseAndCheckpoint` | 4910起G source/checkpoint/verify→F/V，唯一 reducer/lease留R；S+G+P+I：唯一 pause/checkpoint/reducer 及原顺序保留；G source/verification/持久化专属分支分离；P 原 checkpoint；I 跨业务恢复。 | 1487,1831,1950,1966,2450,3284,3431,4496,4910,5051,5076,6473,8379,9282,10173,10354,10409 |
| R 5093→5126 | `ownsTask` | 5126–5132 G/P 原 owner dispatch；未知 false；S+C：唯一 lease owner 校验保持，G controller 分派由接入提供，未知任务 false。 | 442,561,772,812,901,973,1087,1139,1173,1321,1597,1601,1659,1761,1898,1908,1945,2028,2111,2121,2227,2249,2274,2302,2346,2392,3059,3106,3113,3267,3312,3642,3651,3730,3783,3897,4147,4223,4256,4347,4380,4392,4523,4714,5126,5127,5128,5146,5205,5277,5281,5292,5608,5773,5840,5846,5872,5878,5957,6079,6526,6836,6917,6949,7349,7902,7956,8746,8879,8925,9153,9156,9250,9370,9397,9758,9814,10677,11184,11314 |
| R 5115→5148 | `releaseTaskOwnership` | 5148–5156 G release hook；原 lease/rollback；S+C：保留 release 原 lease 及 rollback，不引入第二 owner；G 分派精确断接。 | 3643,3816,3898,5148,9158,9225,9251 |
| R 5216→5254 | `requestPageRouteObservation` | 5254–5309 G pending/retry reason→F；唯一只读入口；S+G+P：统一只读入口及调度保留；G 当前任务/模型失败恢复业务分支归 Flow；P 原分支保持。 | 670,686,1886,5254,5575,7089,11326 |
| R 5282→5320 | `startSelectedTaskObservation` | 5320–5379 G verifier reset 与 I reset hook；S+G+I+P：共享 startup 与 reset 次序；G verifier/观察接入；I cross-task reset；P 原启动。 | 5316,5320 |
| R 5342→5380 | `completeInitialObservation` | 5380–5572 G checkpoint load/route/admission→F/V；P startup 保留；S+G+I+P：共享 run/startup gate，G checkpoint/load/route admission 迁出；I pairing；P startup，不允许冷启动子页自动准入。 | 5362,5380 |
| R 5535→5573 | `schedule` | 5573–5690 G watcher hook/I pair wake；统一 event scheduler；S+G+I+P：统一 event 入口、共享 debounce 与 generation 保留；G watcher/触发条件由专属 owner；I pair 条件；P 原调度。 | 323,769,770,774,783,791,795,805,808,821,992,1841,1862,1863,3695,3697,3702,3998,4082,5368,5547,5573,6690,6691,6693,6705,7063,7071,7081,7085,7090,7450,7454,7462,7470,8240,8246,8307,8313,8369,8372,8385,8395,8403,8425,8434,8455,8840,8843,8845,9401,9450,9455,9462,9469,9567,9571,9580,9586,9735,9963,10013,10123,10143,10297,10302,10308,10312,10321,10325,10329,10336,10342,10347,10356,10363,10368,10373,10413,10666,10674,10680,10682,10791,10903,10904,10910,10916,11039,11043,11050,11067,11299,11300,11304 |
| R 5653→5691 | `readVisibleMessages` | 5691 overload 原委托；S+G+P：无参 overload 留；唯一 read request/历史/恢复门保留；G prepareRead/binding 失败重检；P 原读取。 | 892,931,2959,3071,3092,3162,3390,3415,3947,4459,4515,5691,5693,7094,7260,7473,9837,11071 |
| R 5655→5693 | `readVisibleMessages` | 5757–5781 B06；唯一 request 5783–5784；S+G+P：无参 overload 留；唯一 read request/历史/恢复门保留；G prepareRead/binding 失败重检；P 原读取。 | 892,931,2959,3071,3092,3162,3390,3415,3947,4459,4515,5691,5693,7094,7260,7473,9837,11071 |
| R 5754→5792 | `isMessageReadResultCurrent` | 5815–5822 B07；active OR retained；S+G+P：统一 run/window/visit 校验；G binding/retained 访问判定归专属；P 原读取保护。 | 486,5792,5963,6018,6955,7348 |
| R 5795→5833 | `sendConfirmationReadDeferredReason` | 5839起 G lease/binding veto→F；S+G+P：共同 send-read obligation；G lease/binding 专属 veto；P 原 veto。 | 3077,5833 |
| R 5825→5863 | `sendConfirmationOcrRejectionReason` | 5870–5874 G 捕获 binding 校验→F；S+G+P：共同 fresh/current/baseline checks；G 捕获时 binding 校验；P 原 observed/recovered visit。 | 5863,5965 |
| R 5846→5884 | `sendConfirmationMessageBatchRejectionReason` | 5891起 G active/retained 区分；原 batch/current veto；S+G+P：共同 batch/历史/新鲜性保护；G active 或 retained binding 区分；P 原验证。 | 5881,5884 |
| R 5882→5920 | `requestPendingSendConfirmationOcr` | 5920–6004 B08；仅G捕获、验证、baseline sink迁出；S+G+P：单 OCR flight 与原 callback 顺序保留；G 捕获发起时 binding 和消费；P recovered visit；禁止回调时重取绑定。 | 5920,6962,6992,7288,7299 |
| R 5967→6005 | `resolveBoundSendRead` | 6013–6026 B09；P三路保留；S+G+P：G 来源、fresh/batch binding 与 GreetingReplySource 消费归专属；P 三路保持；不能降级普通 matcher。 | 5993,6005,6968,7002 |
| R 6398→6436 | `handleSendConfirmationResult` | 6444–6458及6520起 G confirmed/UNKNOWN arm→F；S+G+P：共同 CONFIRMED/WAITING 处理；G confirmed durable journal/BACK、UNKNOWN 只读重检；P ledger/quota/回执保留。 | 5996,6436,6971,7006,7291,7412 |
| R 6829→6867 | `handleMessageReadBatch` | 6867–7789 B11–B14/X07–X09；唯一OCR/AI保留；S+G+P：共同解析/OCR/匹配/草稿接口；G read admission、bound visit、current-only draft、no-send/失败/返回消费及 lease 校验；P 原 observed/history/followup；不得整函数移动。 | 491,6867,7358,7379 |
| R 11291→11329 | `invalidateMessageReadTransaction` | 11329共享唯一委托保留；S：唯一 messageReadCoordinator 取消入口，不移动或重复。 | 1634,3358,6668,9090,9195,11329,11338 |
| R 11293→11331 | `invalidatePendingMessageRead` | 11331–11344 G visit/lane clear hook；共同 invalidation；S+G+P：共同取消/代次；G retained visit 与 failure lane 清理归 Flow；P 原状态。 | 944,1048,1252,2991,3127,3145,3765,3896,4068,4285,4374,4851,5009,5639,5779,6148,8933,11139,11331 |
| R 11307→11345 | `cancelMessageReadRetry` | 11345共享唯一委托保留；S：唯一 messageReadCoordinator 取消入口。 | 507,1635,4040,5677,7781,11013,11028,11049,11063,11342,11345 |
| A 185→280 | `Config` | 280起共同配置保持，G参数由G消费；S+C：共同 Adapter 配置保留；G 参数若仅 G 消费则由 G 接入，不改默认值。 | 280,281,282,284,290,4143,4144,4161,4169 |
| A 195→290 | `config` | 290共同配置实例不复制；S+C：共同配置实例不复制；G 独占读取/构造作为接入。 | 289,290,307,308,309,311,316,317,1097,1100,1107,1111,1113 |
| A 268→319 | `sessionComponents` | 319起共享 identity/sample/lock；G repo/recorder hook；S+C：同一 session/identity/lock/sample 实例；G repo/recorder/profile hookup 可断接，不能反向拥有公共事务。 | 319,361,404,410,816,1716,2764,2772,2795,2801,2816,2819,2840,2855,2858,2993,2995,3003,3006,3009,3012,3015,3055,3085,3099,3111,3121,3128,3135,3145,3162,3172,3174,3212,3217,3222,3227,3232,3238,3260,3262,3289,3306,3336,3359,3396,3428,3435,3476,3495,3506,3528,3530,3543,3545,3564,3569,3574,3576,3582,3594,3598,3602,3615,3624,3635,3641,3782,3798,3889,3908,3914,3986 |
| A 315→392 | `pageInspectionComponents` | 401–411 G scroll evidence→W窄只读方法，P优先；S+G+P：共享 readiness/窗口证据；G pending profile 通过窄只读结果；P 原优先顺序及 window id。 | 392,437,458,497,559,572,924,2502 |
| A 473→424 | `inspectGesturePageReadiness` | 476–494 G card proof→W；共同最终门禁保留；S+G：统一执行门禁及独立 browse/private search 保留；G card 精确 request/window/target/lease 证据由专属 owner，缺失仍拒绝，不取消 B-29。 | 424,2210 |
| A 640→613 | `inspectTopLevelSurfaceEvidence` | 613–631原 shared fingerprint/NON_CHAT 不动；S：第三方招呼结构事实及 NON_CHAT/冲突拒绝永久保留，不依赖业务启用。 | 613,656,779,3279,3393 |
| A 804→777 | `inspectUnifiedEntryPage` | 814–828 G profile/card proof→W，P/browse child 原样；S+G+P：公共 top-level 分类、独占 route 与私聊/浏览 child 证据；G card/profile owner proof 可断接，不能把 G 页面认作私聊。 | 777 |
| A 4672→1703 | `attachAiPersonalVisitNavigation` | 1703–1710共享 attach 原位；S：统一 personal visit attach、触摸失效与原租约保持；由各父事务提供访问。 | 1703 |
| A 4682→1713 | `currentAiPersonalVisit` | 1719–1726 G visit proof→W，shared singleOrNull/lease 原样；S+G+P：公共 lease 及单访问合并；G profile/child proof 专属；P inbox proof 保留，不反向依赖 G。 | 338,452,843,1704,1713 |
| A 7562→2697 | `inspectChatPage` | 2711–2727 G bypass、2982–2990 position observe→W；S+G+P：共同 root/snapshot/OCR 与私聊 pending child 保留；G finish child、专属 list bypass、entry-position observe 归 Workflow；共享导航诊断与外部页识别留 shared。 | 2697,3409 |
| A 7919→3029 | `requestContactIdentityCapture` | 3029/3052 overload；3059–3064 busy，3075/3163/3261/3338/3496/3507 predicate，3465/3473 shared proof；S+G+P：原 child capture 原子事务与共享锁保留；G pending/busy/current predicate 由父任务注入，非 G 按原语义；P 返回证明仍需要 shared fingerprint。 | 3029,3049,3052,3188,3237 |
| A 7942→3052 | `requestContactIdentityCapture` | 3052 overload 同上；同一共享 child lock；S+G+P：原 child capture 原子事务与共享锁保留；G pending/busy/current predicate 由父任务注入，非 G 按原语义；P 返回证明仍需要 shared fingerprint。 | 3029,3049,3052,3188,3237 |
| A 8634→3526 | `beginSessionManagement` | 3526起 G reset/position hooks，共同 begin 不动；S+C：共享 run/sample/identity reset 顺序；G run/profile/position reset hook 可断接。 | 3526 |
| A 8647→3540 | `beginSessionManagementAsync` | 3540起 G hooks 保留异步非空条件；S+C：同一异步归档 callback、原非空条件；G hook 可断接。 | 3540 |
| A 8678→3572 | `finishSessionManagement` | 3572起 G reset hook，原 archive/异常；S+C：共同归档关闭、身份 reset、锁与异常语义；G reset hook 可断接。 | 3572 |
| A 8684→3579 | `finishSessionManagementAsync` | 3579起 G reset hook，expected directory 不变；S+C：共同 async finish 与 expected directory 保留，G hook 可断接。 | 3579 |
| A 9505→4079 | `close` | 4079起共同 close；G资源退出 hook；S+C：共同生命周期关闭保留；专属资源仅经显式 hook 关闭。 | 558,2355,3638,3644,3648,3911,3920,3923,4079 |

## 3. B01–B17 切线重新锚定（原合同完整继承）

| ID/当前锚点 | 目标 | 输入、捕获 | 原控制流与安全保护 | 原位退役 |
|---|---|---|---|---|
| B01 3166–3255 | ReceivedGreetingsTaskFlowController.handleActivePage | observation:ObservationResult; inspection:ChatPageSnapshot; greetingDetailIdentityRecheckTransition:Boolean; unverifiedGreetingDetailReturnTransition:Boolean; verifiedEntryCardTransition:Boolean; verifiedEntrySource:Boolean; ordinaryInboxRouteConfirmed:Boolean；ensureAndroidRecoveryReady; performInitialIdleStep; handleGreetingQuotaBoundary; evaluatePageSnapshot; requestGreetingsReturn; scheduleGreetingListContinuation; onVerifiedGreetingEntryRouteRecheck; scheduleFullInspectionAfter; scheduleReceivedGreetingsRecoveryRetry | Boolean: true consumes original branch including early returns; false only DETAIL_READY；双 quota gate 保持；身份重检不读/不发送/不计数；ENTRY_NOT_FOUND 必须真实普通列表证据才请求 exhausted return；各原 delay/purpose 保持 | 原 active branch 替换一次调用，父条件留接入 |
| B02 3306–3345 | integration/paired 原交接 owner | inspection；已验证招呼返回；原 private/greeting yield；confirmCompletionReturn; clearTransitionVeto; private claim verifiedHandoff; finish; resume private returned inbox; record boundary; paired continuation | 原失败时 pause/retry 并 return；成功继续原控制流；先确认返回再 claim；claim 成功前不得 finish；yield 先取后 finish；私聊 unread/unknown/visibleWork 保持 | 不得搬到公共导航 |
| B03 3347–3365 | ReceivedGreetingsTaskFlowController 原延期 + integration/paired 原手动返回接入 | inspection；greeting active；send pending；durableHold release; rowDeferred; private session reset; invalidate; handleSessionListPage | 原 durableHold 或 rowDeferred 失败退出；成功进入原列表处理；不将释放 hold 当发送成功；清私聊字段经既有 executor owner，不能由招呼直接写 | 仅配对接入保留原条件 |
| B04 3371–3392 | ReceivedGreetingsTaskFlowController.onDetailArrival | inspection；previous source；offscreen 条件；原保留 NON_CHAT 源、cancel region refresh、last fingerprint 清理；readVisibleMessages | 原分支消费并 return；保持 offscreen 条件、previous source 约束；不得复用旧坐标 | 共享读取入口由 callback 接线 |
| B05 3430–3496（3497–3506保留） | ReceivedGreetingsTaskFlowController.advanceUnknownPage | inspection；原 observation；legacy verifiedForNextSnapshot；requestUnifiedPauseAndCheckpoint；一次性 legacy proof 消费；evaluateClassified/UnclassifiedPage；原 decision switch | 保持分支原 return 与 fall-through；后续 private unexpected-page 分支不得吞掉；共用 recovery manager 仍唯一；一次性 proof 不复制、不延长 | 未知/恢复分支专属部分迁移；外层 recovery 接入保留 |
| B06 5757–5781（共同 request 5783–5784） | ReceivedGreetingsTaskFlowController.prepareRead | inspection；现有 draft/read obligation/send-control/confirmed-send 判定；ensureGreetingChatBinding; scheduleReceivedGreetingsRecoveryRetry | Boolean admission；false 对应原直接 return；true 继续共用 OCR gate；pending draft 且无原义务等条件保持；私聊原 owns 与 stale greeting binding 清除仍在接入 | 替换 greeting 分支，不复制 read coordinator |
| B07 5815–5822 | ReceivedGreetingsTaskFlowController.acceptReadResultBinding | snapshot；现有 batch/window evidence；greetingBindingRejectReason；matchesMessageReadWindowEvidence（公共） | Boolean，保留先行 WINDOW_STALE/private composer/search/observed-detail 判断；active OR retained binding，不可只看 active；匹配失败不能更新 baseline | 仅迁移 greeting-specific 判定 |
| B08 5920–6004 | 原单一 ChatMessageReadCoordinator / greeting binding validator | 原 history、baseline id、visit token、run gen、原 greeting binding、private recovered visit；原 batch；requestOcr limit=10 forceScheduledDelivery=true sendConfirmation=true；原 timeout/failure；fresh read；resolveBoundSendRead；handle outcome | 原 callback return 标签及 retry 语义；不新增 flight；5903–5915 检查原义务/代次/recovery/base；5917–5923 原 greeting binding+owns vs private；5944–5949 full success/无 failed/truncated 才更新所属 baseline | 保持共享 request；仅把专属验证和 baseline sink 注入 |
| B09 6013–6026 | ReceivedGreetingsTaskFlowController.resolveGreetingBoundSendRead | original/fresh snapshot；batch；原 binding；send obligation；greetingBindingRejectReason；isMessageReadResultCurrent；onRecoveredGreetingSendTransaction；R2-05 ReplySourceEvidence | 原 null/early return 不匹配；成功只提交原恢复 matcher；5975–5988 两份 snapshot+batch window+原 binding；失败按原义务选 send-proof/OCR retry；禁止调用私聊/普通 matcher | 只替换 greeting arm；private recovered 分支不动 |
| B10 6444–6458；6520起 UNKNOWN arm | ReceivedGreetingsTaskFlowController.onSendConfirmationOutcome | 原 status；confirmation id；当前 binding；原 obligation；retainConfirmedGreetingSend; completeConfirmedGreetingSend; scheduleDeferredSendProofRecheck; scheduleFullInspectionAfter | confirmed/UNKNOWN 原 consumed=true；WAITING/NOT_PENDING 共用 dispatch 保留；6405 reset 原 backoff owner；缺 binding/blank id 不成功；UNKNOWN 仅只读复核原 active+sessionRunStarted+!recoveryPending+owns；不重发；原 journal/sample/BACK 顺序 | 仅迁移 6406–6420、6482–6497 招呼 arm |
| B11 6922–6929；6948；6984–6987 | ReceivedGreetingsTaskFlowController.acceptGreetingReadBatch | snapshot；batch；原 binding；greetingBindingRejectReason；原 retry；所属 latest baseline；confirmed send hold | 不匹配返回原外层 early return；匹配才继续；仅 OCR attempted OR targets empty 更新 baseline；6899 私聊 observed 与6908历史分支保持 | 招呼判定/状态出共用读取，历史调度保持原 owner |
| B12 7330–7381（7359–7380 G delivery） | ReceivedGreetingsTaskFlowController.acceptGreetingOcrDelivery | 原 binding；visit/run；original snapshot；fresh snapshot；batch；原 requestOcr 共用；busy guard；原 handleMessageReadBatch | 原 callback 不匹配直接 return；匹配继续原 handleMessageReadBatch(original snapshot)；forceScheduledDelivery=ocrGreetingBinding!=null OR observedDetail；7322–7342 visit/run/active+fresh+same window/session+batch binding；不把 fresh 当原 snapshot | 共享 request/flight 保留；专属回调体迁出 |
| B13 7572–7580；7586–7598 | ReceivedGreetingsTaskFlowController.invokeBoundGreetingDraft | greetingDetail；当前 binding；原 batch/snapshot；captured lease；greetingBindingRejectReason；taskCoordinator.withCurrentLease；R2-05 neutral ReplySourceEvidence；原 current-only draft callback | 保留 runCatching、false on failure、最终 OR isConversationDraftPending()；7530 原外层及 private observed/regular arms 不改；7548 lease gate 仅原 coordinator 非空；lease null/changed false；无新授权 | 移动招呼 callback+lease validation，公共 AI owner 保持 |
| B14 7626起 G terminal arm | ReceivedGreetingsTaskFlowController.finishGreetingReadOutcome | 原 visit/window；snapshot；batch；identity/name；accepted/hold/pending flags；submitGreetingDetailReturn; completeNoSend; sample persistence; 原 retry；logTemporaryOcrResults | 整个 greeting branch 原 return；不得落入 private/history observer；no-reply marker+no send/control/draft pending 才返回；无 receipt/quota；sample 不作成功；accepted/no hold/pending 触发原 retry | 旧终态分支替换专属调用 |
| B15 A 3527/3529/3542/3544/3573/3575/3581/3583；W4714–4722 | MomoReceivedGreetingsWorkflow.resetRunState / receipt methods | 原 state；同一 workflow instance；clearRunReturnReceipts；原 synchronized/volatile；原 shared diagnostic reset 由 composition 保留 | 原 reset 顺序、互斥及所有调用者一致；不得把同步块仍留 adapter 而 receipt 方法锁到 workflow；同一把锁；共享诊断时间戳不变成招呼专属 | 整体迁移专属 reset/receipt；共享 reset 留生命周期 hook |
| B16 A3526–3592 | 原 adapter lifecycle → workflow hook | 原 run name/directory、event、sync/async callbacks；reset greeting；shared identity.resetForRun；sample.beginRun/beginRunAsync/finish；positionMemory.beginRun；record row evidence | 保持同步 begin 即使 null、异步仅非空；finish 异常日志与 close 顺序；event 先 row 后 sample；不新增 archive、不改 runDirectory；移除功能时仅断专属 hook，不删除共用 lifecycle | 生命周期留装配；专属行为交 workflow |
| B17 A392–415；W独立 greetingProfile | 公共 profile evidence + workflow 独立 capture | window id；greeting stage/selected/inflight/window；private pending capture；原 pending OR 判定；windowId 原 private inflight 优先否则 greeting；ContactIdentityManager；共享 lock | 中性 isIdentityProfileScrollPending/identityProfileScrollWindowId 证据契约；非写授权；capture 只创建一次；原 reset 时点；不把两事务变同一可变状态 | 移除 shared owner 中 greeting 专属实例字段/getter；保留通用 capture 与锁 |

### 大型混合方法补充划界

| ID | R现行区段 | 归属及切割保护 |
|---|---|---|
| X01 | 1944–2089 | F return hold/arrival probe；I admission arbitration；保留 ordinary inbox 独立证据、private route won、recovery 优先，不用 UNKNOWN 替代。 |
| X02 | 2090–2219 | I pairWake/verified return/suspended P checkpoint；F return verification；共同 pending navigation source 保留，失败 early return 原样。 |
| X03 | 2220–2481 | F entryCard/identityProfile/detail/unbound/route transition 专属事实；原 package/run/lease/foreground/B-29 门禁、共同 observation sequencing 不动。 |
| X04 | 2482–3071 | F/V G list/detail checkpoint、legacy proof、synchronizeRecoveryConfirmation、defer/completeResume；I P→G handoff；P 原 detail proof；S 唯一 reducer、route gate、sample/retry/claim 保留。 |
| X05 | 3072–3165 | G send-control/read obligation/active detail veto→F；I pair wake；R common draft/lease gate 与 P 原窗口重绑。 |
| X06 | 3256–3305、3393–3429、3497–3523 | P startup/detail/UNKNOWN/opening-session 防御保留；B02–B05 嵌套顺序不变。 |
| X07 | 6867–7016 | F G batch/window/source/latest baseline/confirmed hold；S requiredTask、历史读取，P observed/recovered/ordinary。 |
| X08 | 7017–7563 | P identity/history/observed；S 单 OCR request、busy/timeout、700L*计数两次 retry、fault/visual evidence；F captured binding/validation/defer/current identity；不回调时重选 binding。 |
| X09 | 7564–7789 | F B13/B14 draft/terminal/return；S 原 runCatching 与 AI owner；P durable request key；no-send 不计数，sample 不是发送成功。 |

## 4. 旧 LEGACY 特殊 Runtime 条目逐符号退役映射

排除230条原普通保留项及36条本文件第2节混合项。PRESENT 需按原处置迁移/退役；KEEP_SHARED 不删。无同名旧声明不是自动核销：必须在 R3 检验目标实现和反向引用。

| ID/符号 | 现行R声明 | R精确词面引用 | 目标与已有目标词面证据 | 旧位处置 |
|---|---|---|---|---|
| R2-LEG-HOST-0400 `deferGreetingSendForManualReturn` | 172 | 172,3348 | F+C 原签名；未见同名目标hit | PRESENT；REWIRE_ORIGINAL_CALLBACK_TO_PARENT; REMOVE_OLD_RUNTIME_FIELD |
| R2-LEG-HOST-0406 `onGreetingDraftConversationObserved` | 185 | 185,7575 | F+C 原签名；未见同名目标hit | PRESENT；REWIRE_ORIGINAL_CALLBACK_TO_PARENT; REMOVE_OLD_RUNTIME_FIELD |
| R2-LEG-HOST-0408 `verifyGreetingPreSendModelFailure` | 199 | 199,918 | F+C 原签名；未见同名目标hit | PRESENT；REWIRE_ORIGINAL_CALLBACK_TO_PARENT; REMOVE_OLD_RUNTIME_FIELD |
| R2-LEG-HOST-0410 `onGreetingModelFailureDeferred` | 207 | 207,942 | F+C 原签名；未见同名目标hit | PRESENT；REWIRE_ORIGINAL_CALLBACK_TO_PARENT; REMOVE_OLD_RUNTIME_FIELD |
| R2-LEG-HOST-0417 `receivedGreetingsCheckpointRepository` | 219 | 219,4973,5403,5407 | V/C（route 由原 RecoveryRouteAdapter）；未见同名目标hit | PRESENT；MOVE_RECOVERY_STATE_OR_REWIRE_EXISTING_REGISTRATION |
| R2-LEG-HOST-0419 `receivedGreetingsRecoveryScheduleRepository` | 222 | 222,741,4002 | V/C（route 由原 RecoveryRouteAdapter）；未见同名目标hit | PRESENT；MOVE_RECOVERY_STATE_OR_REWIRE_EXISTING_REGISTRATION |
| R2-LEG-HOST-0425 `greetingNoReplyCompleted` | 233 | 233,7628 | F+C 原签名；未见同名目标hit | PRESENT；REWIRE_ORIGINAL_CALLBACK_TO_PARENT; REMOVE_OLD_RUNTIME_FIELD |
| R2-LEG-HOST-0435 `onVerifiedGreetingEntryRouteRecheck` | 251 | 251,3223 | F+C 原签名；未见同名目标hit | PRESENT；REWIRE_ORIGINAL_CALLBACK_TO_PARENT; REMOVE_OLD_RUNTIME_FIELD |
| R2-LEG-HOST-0437 `onRecoveredGreetingSendTransaction` | 255 | 255,6024 | F+C 原签名；未见同名目标hit | PRESENT；REWIRE_ORIGINAL_CALLBACK_TO_PARENT; REMOVE_OLD_RUNTIME_FIELD |
| R2-LEG-HOST-0448 `receivedGreetingsTaskFlow` | 412 | 412,416,419,446,448,777,810,813,823,898,899,902,930,936,943,969,971,973,1007,1032,1033,1044,1086,1094,1097,1100,1102,1135,1141,1169,1175,1223,1240,1252,1253,1358,1375,1597,1670,1673,1901,1979,1989,2005,2008,2009,2253,2281,2287,2305,2516,2693,2747,2854,2899,2906,3025,3032,3174,3188,3198,3307,3321,3350,3381,3445,3447,3544,3583,3601,3760,3802,3918,4033,4125,4636,4953,5032,5128,5151,5214,5223,5278,5279,5436,5441,5462,5589,5591,5761,5777,5815,5891,5925,5985,6014,6445,6454,6924,6929,6984,7330,7509,7573,7589,7627,7634,7650,7659,8557,8739,8746,8751,8771,8806,8813,9069,9099,9141,9202,9219,9380,9381,9400,9411,11086,11087,11136,11333,11336 | F+C 唯一实例；未见同名目标hit | PRESENT；KEEP_SINGLE_COMPOSITION_INSTANCE; REWIRE_DEPENDENCIES |
| R2-LEG-HOST-0450 `receivedGreetingsTaskActive` | 445 | 445,487,548,572,771,776,806,811,865,900,1087,1139,1173,1319,1357,1374,1404,1543,1595,1658,1760,1836,1897,1907,1944,1961,1975,2004,2090,2204,2226,2241,2248,2273,2302,2346,2392,2413,2428,2434,2470,2533,2540,2614,3041,3058,3098,3106,3112,3136,3166,3261,3347,3371,3423,3430,3537,3651,3716,3918,4166,4391,4404,4522,4713,4763,4944,4952,5075,5107,5158,5193,5205,5277,5292,5588,5606,5712,5714,5720,5732,5750,5757,5800,5806,5815,5839,5870,5891,5925,5926,5955,5985,6013,6079,6358,6444,6520,6548,6674,6786,6885,6912,6922,6930,6940,6948,6965,6978,6984,6988,6995,7011,7013,7491,7509,7516,7525,7845,7882,7902,7952,7967,8018,8244,8311,8546,8684,8983,9027,9138,9153,9369,9396,9433,9454,10152,10434,10509,10523,10543,10560,10954,10987,11090,11171,11183,11228,11272,11315,11321 | F；中性 owner projection；未见同名目标hit | PRESENT；RETIRE_FORWARDING_FIELD; USE_EXISTING_STATE_OWNER |
| R2-LEG-HOST-0451 `awaitingNormalInboxAfterGreetingsReturn` | 447 | 447,1400,1460,1592,1660,1849,1945,2098,2131,2220,2250,2303,2347,2393,2445,3717,4167,4524,4952,5206,5211,5293,5617,9278,9397 | F；中性 owner projection；未见同名目标hit | PRESENT；RETIRE_FORWARDING_FIELD; USE_EXISTING_STATE_OWNER |
| R2-LEG-HOST-0453 `receivedGreetingsPageRecognizer` | 无同名声明 | 无 | F/原专属 watcher；共享 scheduler；未见同名目标hit | OLD_DECL_ABSENT_REVIEW；MOVE_OBSERVATION_MEMBER; KEEP_SHARED_SCHEDULER |
| R2-LEG-HOST-0454 `observeReceivedGreetingsPageForUnifiedValidation` | 无同名声明 | 1989,2009,3583 | F/原专属 watcher；共享 scheduler；ReceivedGreetingsTaskFlowController.kt:171 | OLD_DECL_ABSENT_TARGET_HIT；MOVE_OBSERVATION_MEMBER; KEEP_SHARED_SCHEDULER |
| R2-LEG-HOST-0473 `suspendedPrivateRecovery` | 无同名声明 | 3533,3782,4169 | I；G 自身启动/返回证明交 F；AiReplyTaskOwnership.kt:88,96,100 | OLD_DECL_ABSENT_TARGET_HIT；MOVE_PAIRED_ORCHESTRATION; PRESERVE_BOTH_PARENT_TRANSACTIONS |
| R2-LEG-HOST-0475 `receivedGreetingsCheckpointForUnified` | 无同名声明 | 735,1476,1524,1545,1713,2162,2541,2904,2918,4052,4973,4980,5344,5409,5630,9354 | V/C（route 由原 RecoveryRouteAdapter）；ReceivedGreetingsCheckpointVerification.kt:37 | OLD_DECL_ABSENT_TARGET_HIT；MOVE_RECOVERY_STATE_OR_REWIRE_EXISTING_REGISTRATION |
| R2-LEG-HOST-0476 `receivedGreetingsCheckpointRestoreSource` | 无同名声明 | 2689,4974,5410 | V/C（route 由原 RecoveryRouteAdapter）；ReceivedGreetingsCheckpointVerification.kt:38 | OLD_DECL_ABSENT_TARGET_HIT；MOVE_RECOVERY_STATE_OR_REWIRE_EXISTING_REGISTRATION |
| R2-LEG-HOST-0478 `receivedGreetingsRecoveryRoute` | 604 | 604,616,2118,2230,2351,2468,2497,2511,2518,2528,2558,2692,2883,2897,3538,4881,4957,9324 | V/C（route 由原 RecoveryRouteAdapter）；未见同名目标hit | PRESENT；MOVE_RECOVERY_STATE_OR_REWIRE_EXISTING_REGISTRATION |
| R2-LEG-HOST-0486 `currentSessionKey` | 636 | 636,637,638,1330,1962,2206,2987,3353,3393,3497,4098,4171,4275,4413,4439,4720,4734,5164,6389,6504,6837,7194,7199,7713,7990,8644,8689,8712,9031,9086,9190,9478,9538,9652,9668,9769,9878,9951,10054 | 原 private traversal executor；未见同名目标hit | PRESENT；RETIRE_FORWARDING_FIELD; USE_EXISTING_STATE_OWNER |
| R2-LEG-HOST-0487 `currentSessionName` | 639 | 639,640,641,3355,4099,7719,7991,9088,9192,9653,9669,9770,9882,9885,9891,10041 | 原 private traversal executor；未见同名目标hit | PRESENT；RETIRE_FORWARDING_FIELD; USE_EXISTING_STATE_OWNER |
| R2-LEG-HOST-0488 `currentSessionCandidate` | 642 | 642,643,644,1276,1323,1610,1732,1735,1738,2192,3356,4100,4171,4726,5161,5751,6042,6403,6503,6771,6827,6933,7013,7077,7098,7121,7138,7274,7308,7511,7992,9089,9193,9654,9670,9723,9771,9887,9893,10052 | 原 private traversal executor；未见同名目标hit | PRESENT；RETIRE_FORWARDING_FIELD; USE_EXISTING_STATE_OWNER |
| R2-LEG-HOST-0489 `currentSessionReadCaptured` | 645 | 645,646,647,3357,4101,6426,6500,7714,7983,7993,9194,9655,9772 | 原 private traversal executor；未见同名目标hit | PRESENT；RETIRE_FORWARDING_FIELD; USE_EXISTING_STATE_OWNER |
| R2-LEG-HOST-0490 `currentSessionWindowKey` | 648 | 648,649,650,786,847,878,1275,1277,1339,1346,2207,2494,2828,2938,3354,4103,4276,4439,4722,4728,5728,5824,5854,5892,6102,6195,6198,6364,6365,6555,6556,6597,6598,6807,6822,6932,7014,7050,7069,7075,7264,7265,7688,7995,9087,9191,9656,9773,9958,10088,10094,10105,10182,10183,10370,11095 | 原 private traversal executor；未见同名目标hit | PRESENT；RETIRE_FORWARDING_FIELD; USE_EXISTING_STATE_OWNER |
| R2-LEG-HOST-0499 `receivedGreetingsPageProbePending` | 无同名声明 | 无 | I；G 自身启动/返回证明交 F；AiReplyTaskOwnership.kt:90 | OLD_DECL_ABSENT_TARGET_HIT；MOVE_PAIRED_ORCHESTRATION; PRESERVE_BOTH_PARENT_TRANSACTIONS |
| R2-LEG-HOST-0501 `receivedGreetingsOwnershipRecheckPending` | 无同名声明 | 无 | I；G 自身启动/返回证明交 F；AiReplyTaskOwnership.kt:91 | OLD_DECL_ABSENT_TARGET_HIT；MOVE_PAIRED_ORCHESTRATION; PRESERVE_BOTH_PARENT_TRANSACTIONS |
| R2-LEG-HOST-0502 `receivedGreetingsProbeOrdinaryInboxConfirmed` | 无同名声明 | 无 | I；G 自身启动/返回证明交 F；AiReplyTaskOwnership.kt:92 | OLD_DECL_ABSENT_TARGET_HIT；MOVE_PAIRED_ORCHESTRATION; PRESERVE_BOTH_PARENT_TRANSACTIONS |
| R2-LEG-HOST-0503 `receivedGreetingsProbePrivateRouteWon` | 无同名声明 | 无 | I；G 自身启动/返回证明交 F；AiReplyTaskOwnership.kt:93 | OLD_DECL_ABSENT_TARGET_HIT；MOVE_PAIRED_ORCHESTRATION; PRESERVE_BOTH_PARENT_TRANSACTIONS |
| R2-LEG-HOST-0508 `receivedGreetingsCheckpointVerifier` | 728 | 728,735,1476,1479,1524,1544,1545,1567,1568,1713,1714,1885,2162,2541,2564,2567,2685,2689,2706,2752,2769,2788,2797,2799,2806,2807,2904,2905,2918,3019,3439,3440,3443,3444,3769,4051,4052,4063,4126,4892,4972,4973,4974,4980,5300,5342,5344,5409,5410,5455,5630,5632,9197,9354,9355,9356,10955,10956 | V/C（route 由原 RecoveryRouteAdapter）；未见同名目标hit | PRESENT；MOVE_RECOVERY_STATE_OR_REWIRE_EXISTING_REGISTRATION |
| R2-LEG-HOST-0510 `receivedGreetingsUserActive` | 748 | 748,1843,1865,4119,5294 | R 共享原实现/中性名称；未见同名目标hit | PRESENT；KEEP_SHARED_INTERACTION_STATE_NEUTRALIZE_NAME |
| R2-LEG-HOST-0512 `receivedGreetingsQuietTask` | 750 | 750,1853,1854,1862,1864,4116,4117 | R 共享原实现/中性名称；未见同名目标hit | PRESENT；KEEP_SHARED_INTERACTION_STATE_NEUTRALIZE_NAME |
| R2-LEG-HOST-0513 `receivedGreetingsQuietGeneration` | 751 | 751,1852,1857,1863,4118 | R 共享原实现/中性名称；未见同名目标hit | PRESENT；KEEP_SHARED_INTERACTION_STATE_NEUTRALIZE_NAME |
| R2-LEG-HOST-0523 `scheduleGreetingModelFailureRecovery` | 896 | 826,896,922,939,5280 | F；未见同名目标hit | PRESENT；MOVE_MEMBER_REMOVE_OLD_IMPLEMENTATION |
| R2-LEG-HOST-0524 `pendingGreetingDetailReturnBinding` | 963 | 963,970,980,982,983,993,994,11335 | F；未见同名目标hit | PRESENT；MOVE_MEMBER_REMOVE_OLD_IMPLEMENTATION |
| R2-LEG-HOST-0525 `submitGreetingDetailReturn` | 965 | 936,965,1043,7634,11136 | F；未见同名目标hit | PRESENT；MOVE_MEMBER_REMOVE_OLD_IMPLEMENTATION |
| R2-LEG-HOST-0526 `completeConfirmedGreetingSend` | 1006 | 1006,6456,6985 | F；未见同名目标hit | PRESENT；MOVE_MEMBER_REMOVE_OLD_IMPLEMENTATION |
| R2-LEG-HOST-0527 `GreetingChatEvidence` | 1062 | 1062,1072,1118,1210 | F；未见同名目标hit | PRESENT；MOVE_MEMBER_REMOVE_OLD_IMPLEMENTATION |
| R2-LEG-HOST-0528 `GreetingChatAdmission` | 1071 | 1071,1072,1073,1080,1081,1088,1090,1095,1099,1101,1104,1109,1115,1117,1145,1151,1228,1246,1250,2290 | F；未见同名目标hit | PRESENT；MOVE_MEMBER_REMOVE_OLD_IMPLEMENTATION |
| R2-LEG-HOST-0529 `inspectGreetingChatAdmission` | 1076 | 1076,1144,1227,1245,2290 | F；未见同名目标hit | PRESENT；MOVE_MEMBER_REMOVE_OLD_IMPLEMENTATION |
| R2-LEG-HOST-0530 `greetingBindingRejectReason` | 1133 | 914,1008,1133,1236,3059,5816,5841,5873,5956,6015,6016,6923,6949,7012,7368,7574,11134 | F；未见同名目标hit | PRESENT；MOVE_MEMBER_REMOVE_OLD_IMPLEMENTATION |
| R2-LEG-HOST-0531 `greetingBoundReadPreparationRejectReason` | 1167 | 1167,1235,2297 | F；未见同名目标hit | PRESENT；MOVE_MEMBER_REMOVE_OLD_IMPLEMENTATION |
| R2-LEG-HOST-0532 `compareGreetingBindingEvidence` | 1209 | 1153,1209,1229 | F；未见同名目标hit | PRESENT；MOVE_MEMBER_REMOVE_OLD_IMPLEMENTATION |
| R2-LEG-HOST-0533 `isVerifiedRecoveredGreetingDetail` | 1222 | 1222,2498,2548,2853 | F；未见同名目标hit | PRESENT；MOVE_MEMBER_REMOVE_OLD_IMPLEMENTATION |
| R2-LEG-HOST-0534 `ensureGreetingChatBinding` | 1234 | 1234,5765 | F；未见同名目标hit | PRESENT；MOVE_MEMBER_REMOVE_OLD_IMPLEMENTATION |
| R2-LEG-HOST-0538 `requestReceivedGreetingsFallbackCheck` | 1356 | 424,1356 | F/原专属 watcher；共享 scheduler；未见同名目标hit | PRESENT；MOVE_OBSERVATION_MEMBER; KEEP_SHARED_SCHEDULER |
| R2-LEG-HOST-0539 `requestReceivedGreetingsSnapshot` | 1373 | 425,1373 | F/原专属 watcher；共享 scheduler；未见同名目标hit | PRESENT；MOVE_OBSERVATION_MEMBER; KEEP_SHARED_SCHEDULER |
| R2-LEG-HOST-0542 `retainReadOnlyGreetingNavigationSource` | 1576 | 1576,1631,2384,3384 | R 共享原实现/中性名称；未见同名目标hit | PRESENT；NEUTRALIZE_NAME_RETAIN_SHARED_READ_ONLY_COMPARISON |
| R2-LEG-HOST-0546 `waitForPendingGreetingsNavigationEvidence` | 1657 | 1458,1657,2378 | F；未见同名目标hit | PRESENT；MOVE_MEMBER_REMOVE_OLD_IMPLEMENTATION |
| R2-LEG-HOST-0555 `captureGreetingPreSendOutgoingKeys` | 1896 | 1896 | F；未见同名目标hit | PRESENT；MOVE_MEMBER_REMOVE_OLD_IMPLEMENTATION |
| R2-LEG-HOST-0558 `tryVerifiedPrivateRecoveryToGreetingsHandoff` | 3524 | 2482,3524 | I；G 自身启动/返回证明交 F；未见同名目标hit | PRESENT；MOVE_PAIRED_ORCHESTRATION; PRESERVE_BOTH_PARENT_TRANSACTIONS |
| R2-LEG-HOST-0559 `scheduleCrossTaskGreetingsHandoffReadOnlyRetry` | 3691 | 3610,3670,3691 | I；G 自身启动/返回证明交 F；未见同名目标hit | PRESENT；MOVE_PAIRED_ORCHESTRATION; PRESERVE_BOTH_PARENT_TRANSACTIONS |
| R2-LEG-HOST-0560 `hasPendingGreetingsReturnIntent` | 3715 | 3715,3730,3783 | I；G 自身启动/返回证明交 F；未见同名目标hit | PRESENT；MOVE_PAIRED_ORCHESTRATION; PRESERVE_BOTH_PARENT_TRANSACTIONS |
| R2-LEG-HOST-0561 `verifyGreetingsToPrivateHandoff` | 3722 | 2134,3722 | I；G 自身启动/返回证明交 F；未见同名目标hit | PRESENT；MOVE_PAIRED_ORCHESTRATION; PRESERVE_BOTH_PARENT_TRANSACTIONS |
| R2-LEG-HOST-0562 `finishGreetingsToPrivateHandoff` | 3759 | 3322,3759,3815 | I；G 自身启动/返回证明交 F；未见同名目标hit | PRESENT；MOVE_PAIRED_ORCHESTRATION; PRESERVE_BOTH_PARENT_TRANSACTIONS |
| R2-LEG-HOST-0563 `tryRearmSuspendedPrivateRecovery` | 3777 | 2145,3777 | I；G 自身启动/返回证明交 F；未见同名目标hit | PRESENT；MOVE_PAIRED_ORCHESTRATION; PRESERVE_BOTH_PARENT_TRANSACTIONS |
| R2-LEG-HOST-0564 `restoreSuspendedPrivateRecovery` | 3831 | 3665,3806,3831 | I；G 自身启动/返回证明交 F；未见同名目标hit | PRESENT；MOVE_PAIRED_ORCHESTRATION; PRESERVE_BOTH_PARENT_TRANSACTIONS |
| R2-LEG-HOST-0565 `pauseForReceivedGreetingsPageTransition` | 3884 | 2029,2050,3884 | I；G 自身启动/返回证明交 F；未见同名目标hit | PRESENT；MOVE_PAIRED_ORCHESTRATION; PRESERVE_BOTH_PARENT_TRANSACTIONS |
| R2-LEG-HOST-0583 `clearReceivedGreetingsOwnershipRecheckForVerifiedInboxReturn` | 4657 | 3311,4657 | I；G 自身启动/返回证明交 F；未见同名目标hit | PRESENT；MOVE_PAIRED_ORCHESTRATION; PRESERVE_BOTH_PARENT_TRANSACTIONS |
| R2-LEG-HOST-0598 `isReceivedGreetingsRecoveryPending` | 5133 | 1881,5133 | F+C 精确接入；未见同名目标hit | PRESENT；KEEP_EXPLICIT_COMPOSITION_HOOK_ONLY; DELEGATE_TO_EXISTING_OWNER |
| R2-LEG-HOST-0605 `isVerifiedGreetingsNavigationPending` | 5204 | 5204 | F+C 精确接入；未见同名目标hit | PRESENT；KEEP_EXPLICIT_COMPOSITION_HOOK_ONLY; DELEGATE_TO_EXISTING_OWNER |
| R2-LEG-HOST-0653 `handlePrivateQuotaBoundary` | 8683 | 8007,8683,9052 | I；G 自身启动/返回证明交 F；未见同名目标hit | PRESENT；MOVE_PAIRED_ORCHESTRATION; PRESERVE_BOTH_PARENT_TRANSACTIONS |
| R2-LEG-HOST-0654 `handleGreetingQuotaBoundary` | 8745 | 3187,3189,8745 | I；G 自身启动/返回证明交 F；未见同名目标hit | PRESENT；MOVE_PAIRED_ORCHESTRATION; PRESERVE_BOTH_PARENT_TRANSACTIONS |
| R2-LEG-HOST-0655 `schedulePairedContinuation` | 8782 | 3344,8782 | I；G 自身启动/返回证明交 F；未见同名目标hit | PRESENT；MOVE_PAIRED_ORCHESTRATION; PRESERVE_BOTH_PARENT_TRANSACTIONS |
| R2-LEG-HOST-0656 `scheduleGreetingListContinuation` | 8805 | 3236,3459,8805 | F；未见同名目标hit | PRESENT；MOVE_MEMBER_REMOVE_OLD_IMPLEMENTATION |
| R2-LEG-HOST-0657 `requestPairWake` | 8823 | 8795,8800,8823,8826,8832 | I；G 自身启动/返回证明交 F；AiReplyTaskOwnership.kt:164 | PRESENT；MOVE_PAIRED_ORCHESTRATION; PRESERVE_BOTH_PARENT_TRANSACTIONS |
| R2-LEG-HOST-0658 `enterPairIdle` | 8831 | 8792,8831 | I；G 自身启动/返回证明交 F；未见同名目标hit | PRESENT；MOVE_PAIRED_ORCHESTRATION; PRESERVE_BOTH_PARENT_TRANSACTIONS |
| R2-LEG-HOST-0659 `invalidatePairWakeEvidence` | 8851 | 1407,1459,8851,8881,8891 | I；G 自身启动/返回证明交 F；未见同名目标hit | PRESENT；MOVE_PAIRED_ORCHESTRATION; PRESERVE_BOTH_PARENT_TRANSACTIONS |
| R2-LEG-HOST-0660 `resetPairWake` | 8856 | 4093,5439,8856,8935,8965,9183 | I；G 自身启动/返回证明交 F；未见同名目标hit | PRESENT；MOVE_PAIRED_ORCHESTRATION; PRESERVE_BOTH_PARENT_TRANSACTIONS |
| R2-LEG-HOST-0661 `waitForPairWakeEvidence` | 8861 | 3099,8861,8887,8903,8916,8927 | I；G 自身启动/返回证明交 F；未见同名目标hit | PRESENT；MOVE_PAIRED_ORCHESTRATION; PRESERVE_BOTH_PARENT_TRANSACTIONS |
| R2-LEG-HOST-0662 `observePairWake` | 8870 | 2094,8870 | I；G 自身启动/返回证明交 F；未见同名目标hit | PRESENT；MOVE_PAIRED_ORCHESTRATION; PRESERVE_BOTH_PARENT_TRANSACTIONS |
| R2-LEG-HOST-0663 `requestGreetingsAfterPrivateTraversal` | 8982 | 8187,8522,8982 | I；G 自身启动/返回证明交 F；未见同名目标hit | PRESENT；MOVE_PAIRED_ORCHESTRATION; PRESERVE_BOTH_PARENT_TRANSACTIONS |
| R2-LEG-HOST-0664 `startReceivedGreetingsTask` | 9022 | 8561,8741,9014,9022 | I；G 自身启动/返回证明交 F；未见同名目标hit | PRESENT；MOVE_PAIRED_ORCHESTRATION; PRESERVE_BOTH_PARENT_TRANSACTIONS |
| R2-LEG-HOST-0665 `ConfirmedGreetingsListEvidence` | 9114 | 2043,3046,3649,9114,9115,9116,9117,9120,9132,9145,9166,9167,9168 | F，I 仅消费结果；未见同名目标hit | PRESENT；MOVE_PAIRED_ORCHESTRATION; PRESERVE_BOTH_PARENT_TRANSACTIONS |
| R2-LEG-HOST-0666 `startReceivedGreetingsTaskFromConfirmedPage` | 9120 | 2042,3045,3648,9120 | I；G 自身启动/返回证明交 F；未见同名目标hit | PRESENT；MOVE_PAIRED_ORCHESTRATION; PRESERVE_BOTH_PARENT_TRANSACTIONS |
| R2-LEG-HOST-0667 `claimAndBeginReceivedGreetingsTask` | 9215 | 9067,9139,9215 | F，I 仅消费结果；未见同名目标hit | PRESENT；MOVE_PAIRED_ORCHESTRATION; PRESERVE_BOTH_PARENT_TRANSACTIONS |
| R2-LEG-HOST-0668 `completionReturnSourceFingerprint` | 9265 | 2110,9265,9313 | F；未见同名目标hit | PRESENT；MOVE_MEMBER_REMOVE_OLD_IMPLEMENTATION |
| R2-LEG-HOST-0669 `invalidateGreetingsCompletionReturnEvidence` | 9269 | 5619,9269,9280,9321 | F；未见同名目标hit | PRESENT；MOVE_MEMBER_REMOVE_OLD_IMPLEMENTATION |
| R2-LEG-HOST-0670 `isGreetingsCompletionReturnRecovery` | 9273 | 2099,2498,5031,9273 | F；未见同名目标hit | PRESENT；MOVE_MEMBER_REMOVE_OLD_IMPLEMENTATION |
| R2-LEG-HOST-0671 `holdGreetingsCompletionReturn` | 9277 | 1401,1461,1850,2122,2446,9277,9305,9317,9338,9348,9389,9424 | F；未见同名目标hit | PRESENT；MOVE_MEMBER_REMOVE_OLD_IMPLEMENTATION |
| R2-LEG-HOST-0672 `recoverGreetingsCompletionReturn` | 9295 | 2100,9295 | F；未见同名目标hit | PRESENT；MOVE_MEMBER_REMOVE_OLD_IMPLEMENTATION |
| R2-LEG-HOST-0673 `requestGreetingsReturn` | 9365 | 3208,3463,8777,8816,9365 | F；未见同名目标hit | PRESENT；MOVE_MEMBER_REMOVE_OLD_IMPLEMENTATION |
| R2-LEG-HOST-0674 `handleGreetingsReturnResult` | 9408 | 9402,9405,9408 | F；未见同名目标hit | PRESENT；MOVE_MEMBER_REMOVE_OLD_IMPLEMENTATION |
| R2-LEG-HOST-0702 `scheduleReceivedGreetingsRecoveryRetry` | 10950 | 1019,1038,1052,1553,2400,2974,3093,3202,3212,3227,3308,3317,3451,3466,3471,3476,3481,3486,3491,3739,3791,3803,5767,7495,7640,7671,8756,8761,8773,9101,9204,9287,9371,9375,9419,10950,11142,11262,11322 | F；未见同名目标hit | PRESENT；MOVE_MEMBER_REMOVE_OLD_IMPLEMENTATION |

## 5. Adapter 直接接线、原位退役

| 现行锚点 | 目标及旧位操作 |
|---|---|
| A347/3465/3473；W2966/2983–2989 | 原双窗口结构验证 Boolean 归现有 shared/page owner，A/W改同一实现；删除W旧结构体，第三方招呼页仍 NON_CHAT/拒写。 |
| A401–411 | W.isIdentityProfileScrollPending(windowId):Boolean / identityProfileScrollWindowId():Int?；删A直读stage/selected/profile state；P原优先。 |
| A476–494、814–828 | W 原 exact card request/window/target/lease proof；删A直访 nested sealed type/controller/target signature；原最终安全门禁在A；缺G仍拒绝。 |
| A1499–1515；W303–304/395–418/4721–4722 | 共同 signature/time/recordMomoNavigationEvidence(tree) 归共享导航 owner，W复用；保持 reset 时点、隐私、去重/节流。 |
| A1719–1726 | 父访问提供 ownerCurrent(anchor)，W.currentOwnedPersonalVisit(lease):PersonalVisit?；共享 singleOrNull/lease 保留，P不调用G。 |
| A2711–2727、2982–2990 | W.finishGreetingDetailIdentityRecheck 与 list bypass、position observe(snapshot):Unit；删A直写G state；共享 recognition invalidation 和 NON_CHAT 保留。 |
| A3059–3064、3783–3785 | W.isNavigationGestureBusy() 与原独立日志事实；不直接访问四个 G flags。 |
| A3075/3163/3261/3338/3496/3507；W3227–3229 | 父访问 ownerCurrent(anchor)；G === anchor/visit，P非G原语义；同一共享锁；未注册G不默认许可。 |
| A3527/3529/3530/3542/3544/3546/3568/3573/3575/3581/3583 | G run begin/reset/profile/position/event hooks；共同 sample/identity/归档原顺序；异步非空条件、event row 先于 sample。 |
| A3894–3895 | W.sampleAttribution():Pair<String?,String?>；共同历史两个字段保留；断 provider 后无G sample producer。 |

### W 对宿主的直接成员引用（逐名定位）

现有宿主引用不得扩为任意写状态；原实例不复制，sessionComponents/profileTransaction/chatComponents 的对象型间接闭包仍须R3核实。

| host member | W实际行 |
|---|---|
| `sessionComponents` | 200,258,2240,2851,3143,3173,3185,3233,3776,3837,4039,4065,4734 |
| `sayHiTraversalCheckpointRepository` | 257 |
| `scheduleReadOnlyObservation` | 277 |
| `captureOcrTaskLease` | 279,669,2386,3157,3255,3507,3721,3758 |
| `onLog` | 295,386,407,489,507,524,561,567,572,576,584,590,619,629,635,645,648,652,660,672,675,690,697,719,738,743,757,767,774,781,783,794,806,837,850,883,908,916,924,927,945,948,962,976,980,995,1080,1094,1171,1184,1191,1294,1298,1306,1315,1350,1366,1371,1382,1386,1397,1405,1426,1431,1447,1457,1467,1471,1474,1486,1490,1497,1504,1536,1541,1549,1556,1561,1671,1706,1716,1744,1776,1822,1825,1829,1838,1850,1876,1889,1903,1925,1945,1954,2001,2006,2017,2048,2053,2069,2111,2131,2139,2165,2179,2185,2197,2200,2224,2241,2242,2243,2244,2268,2274,2289,2303,2310,2331,2349,2412,2414,2419,2430,2434,2442,2456,2463,2472,2486,2493,2496,2650,2652,2657,2682,2728,2737,2746,2748,2781,2788,2790,2857,2869,2874,2886,2903,2905,2924,2997,3051,3190,3246,3308,3318,3331,3365,3402,3437,3454,3460,3483,3485,3712,3754,3794,3822,3871,3954,4041,4067,4100,4109,4164,4166,4170,4191,4200,4243,4272,4278,4280,4282,4295,4347,4386,4399,4405,4410,4425,4441,4445,4454,4460,4466,4471,4487,4493,4503,4524,4526,4528,4535,4547,4562,4596,4616,4628,4646,4667,4679,4681,4724 |
| `receivedGreetingsSendReturnRepository` | 332,1837,1924,3778,4227 |
| `isAiReplyUiOperationOwned` | 342,1006,1122,1153,1256,3158,3760 |
| `accessibilityGateway` | 398,477,638,640,895,899,1090,1109,1163,1237,1326,1332,1341,1400,1454,1489,1577,1598,1604,1684,1714,1930,2159,2163,2221,2346,2395,2516,2613,2757,2762,2972,2975,2986,2988,3107,3525,3708,3764,3766,3841,3850,3977,4007,4012,4014,4037,4224,4256,4267,4533,4541 |
| `activityClass` | 435,555,2426,2450,2480,3847,3890 |
| `inspectCurrentChatDetailFingerprint` | 565,707,817,2427,2452,2482,3197,3266,3292,3387,3396,3458,3468,3621,3631,3639,3676 |
| `profileTransaction` | 570,600,639,667,722,1823,1901,2262,2267,2804,3034,3042,3314,3510 |
| `rootAccess` | 610,625,893,988,2779,2970,2984,3762,3839 |
| `observeNearbyPage` | 669,3506 |
| `targetPackage` | 821,894,897,991,1369,1401,1583,1601,1684,1713,2161,2509,2703,2761,2971,2973,2978,2985,2987,3500,3514,3527,3534,3547,3609,3618,3628,3636,3645,3649,3763,3765,3788,3840,3842,3846,3918,3919,4026,4037 |
| `chatComponents` | 896,989,3844 |
| `gesturePolicy` | 1113,1151,1246,1286,1493,1528,2222,2347,2393,3069,3074,3743,4557,4610 |
| `inspectReceivedGreetingsReadiness` | 1120,1452,3915 |
| `isBoundAiReplyUiOperationOwned` | 1122,1154,1257,3159,3761 |
| `inspectChatPage` | 1364,1409 |
| `resolveSessionListSwipeViewport` | 1482 |
| `conversationFilterSettings` | 2065 |
| `latestDialogWindowObservation` | 2777 |
| `submitChatActivityReturn` | 2950 |
| `requestContactIdentityCapture` | 3172 |
| `diagnostics` | 3249,3714 |
| `currentAiPersonalVisit` | 3505 |
| `pageNavigation` | 3797,3806 |
| `context` | 4540 |

## 6. 20类外部接入断接裁决

此表不是最终删除白名单；精确直接证据见下表。未逐个读取的消费者仍须R3核验，不把类别当可执行删除清单。

| ID/原类 | 断接/保留 |
|---|---|
| BIR-INT-01 task id | G task id活动注册断接，历史ID保留 |
| BIR-INT-02 launch/runtime mode | 仅G launch/selection退出，P/browse/default不变 |
| BIR-INT-03 page fingerprint/recognizer | G recognizer退役，shared fingerprint/NON_CHAT/拒写保留 |
| BIR-INT-04 policy registration | registry G resolve arm/import移除，unknown null保留 |
| BIR-INT-05 paired quota/handoff | I G quota/handoff/wake hook卸载，P ledger/运行保留 |
| BIR-INT-06 page observation watcher | G watcher注册/回调断接，公共观察保留 |
| BIR-INT-07 recovery route/checkpoint | G recovery route/verifier/checkpoint断接，S reducer/P route保留 |
| BIR-INT-08 private return checkpoint handoff | P checkpoint/save/restore保留，仅跨G takeover hook断接 |
| BIR-INT-09 platform transaction registration | C G port/workflow/repo与A hook断接，shared能力保留 |
| BIR-INT-10 composer write scope | 撤销G composer活动授权，保留共享拒写；不将G页面授权P |
| BIR-INT-11 send/return journal port | G journal producer断接，旧历史只读不重放 |
| BIR-INT-12 traversal checkpoint persistence | G checkpoint/schedule producer断接，不清历史 |
| BIR-INT-13 diagnostic active producer | G active incident/sample producer断接，history/export/schema保留 |
| BIR-INT-14 sample store | G recorder/attribution断接，唯一sample/ZIP保持 |
| BIR-INT-15 test suite | 隔离副本仅纯G入口/场景退出，非G及共同正负例保留 |
| BIR-INT-16 architecture/acceptance contract | 隔离副本仅纯G evidence requirement退出，不降安全门禁 |
| BIR-INT-17 source export workflow | 精确删除G专属source export路径项 |
| BIR-INT-18 Momo profile identity parser | 共享identity parser保留 |
| BIR-INT-19 stable list-return confirmation | 共享稳定返回/image/profile proof保留 |
| BIR-INT-20 profile distance and display normalization helpers | 共享normalize/hash/identity evidence保留，G row matcher退役 |

### 6.1 现行直接生产接线：逐行词面索引

含合法历史/共享事实，不得按名称一律删除。

| 文件/固定blob | 命中行 |
|---|---|
| business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt `a6d9956253bd3cb1bdb020d8251b2cf3c5c53f56` | 2,3,4,5,6,39,43,44,83,102,103,104,137,140,141,171,172,184,185,199,206,207,218,219,222,232,233,250,251,254,255,268,343,344,345,353,354,375,376,381,383,385,386,387,412,414,415,416,417,419,422,424,425,445,446,447,448,487,548,572,586,596,604,605,606,616,728,734,735,741,748,750,751,764,771,776,777,782,806,810,811,812,813,820,823,824,826,831,865,896,898,899,900,901,902,909,914,918,920,922,929,930,935,936,938,939,941,942,943,951,956,960,963,965,969,970,971,973,980,982,983,993,994,1006,1007,1008,1010,1015,1018,1019,1025,1032,1033,1037,1038,1043,1044,1047,1051,1052,1058,1062,1071,1072,1073,1076,1080,1081,1084,1086,1087,1088,1090,1094,1095,1097,1099,1100,1101,1102,1104,1109,1113,1115,1117,1118,1133,1135,1139,1141,1144,1145,1146,1151,1153,1161,1167,1169,1173,1175,1181,1201,1207,1209,1210,1213,1222,1223,1225,1227,1228,1229,1233,1234,1235,1236,1240,1241,1242,1245,1246,1247,1250,1252,1253,1254,1265,1319,1356,1357,1358,1360,1368,1373,1374,1375,1377,1383,1400,1401,1404,1420,1458,1460,1461,1474,1475,1476,1479,1524,1543,1544,1545,1548,1551,1553,1556,1558,1567,1568,1569,1576,1588,1592,1595,1596,1597,1598,1601,1631,1643,1657,1658,1659,1660,1670,1673,1680,1686,1712,1713,1714,1718,1760,1817,1836,1843,1846,1847,1849,1850,1852,1853,1854,1857,1859,1860,1862,1863,1864,1865,1881,1885,1895,1896,1897,1898,1901,1907,1928,1935,1944,1945,1950,1961,1973,1975,1976,1977,1978,1979,1980,1983,1989,1990,1991,1992,1993,2000,2001,2004,2005,2007,2008,2009,2011,2016,2020,2021,2029,2031,2032,2035,2041,2042,2043,2045,2046,2048,2049,2050,2053,2054,2055,2056,2059,2060,2079,2090,2098,2099,2100,2111,2113,2118,2121,2122,2131,2133,2134,2140,2144,2161,2162,2164,2204,2209,2218,2220,2226,2227,2229,2230,2234,2239,2240,2241,2247,2248,2249,2250,2253,2255,2260,2262,2263,2265,2268,2270,2271,2272,2273,2274,2281,2282,2286,2287,2288,2290,2294,2295,2297,2298,2300,2301,2302,2303,2305,2309,2310,2311,2312,2313,2314,2315,2316,2317,2318,2319,2322,2328,2340,2344,2345,2346,2347,2351,2354,2357,2364,2374,2375,2378,2384,2388,2391,2392,2393,2395,2400,2402,2413,2420,2421,2428,2434,2442,2445,2446,2462,2468,2470,2482,2496,2497,2498,2499,2507,2509,2511,2516,2517,2518,2525,2528,2533,2534,2535,2540,2541,2542,2543,2544,2545,2546,2548,2549,2553,2557,2558,2564,2567,2614,2634,2639,2678,2679,2685,2689,2692,2693,2706,2740,2742,2744,2747,2749,2752,2768,2769,2788,2796,2797,2799,2806,2807,2808,2853,2854,2882,2883,2897,2899,2903,2904,2905,2906,2917,2918,2951,2952,2973,2974,3019,3020,3025,3029,3032,3041,3043,3045,3046,3058,3059,3090,3093,3098,3106,3112,3122,3136,3166,3167,3168,3169,3174,3175,3178,3185,3187,3188,3189,3191,3198,3202,3206,3207,3208,3211,3212,3217,3218,3222,3223,3227,3229,3234,3236,3238,3242,3243,3245,3247,3249,3251,3254,3261,3262,3306,3307,3308,3311,3317,3320,3321,3322,3323,3330,3332,3335,3344,3347,3348,3350,3371,3379,3381,3382,3384,3423,3430,3431,3433,3439,3440,3441,3443,3444,3445,3447,3450,3451,3452,3457,3459,3461,3462,3463,3465,3466,3470,3471,3475,3476,3480,3481,3485,3486,3490,3491,3516,3524,3528,3535,3537,3538,3543,3544,3555,3557,3558,3559,3560,3562,3564,3571,3576,3583,3584,3585,3586,3589,3596,3601,3603,3610,3616,3619,3633,3648,3649,3651,3653,3654,3658,3670,3671,3680,3691,3692,3693,3695,3696,3697,3706,3715,3716,3717,3722,3727,3730,3739,3742,3751,3759,3760,3761,3762,3763,3768,3769,3783,3791,3802,3803,3815,3820,3884,3885,3891,3901,3917,3918,3977,3978,4002,4029,4033,4051,4052,4063,4116,4117,4118,4119,4125,4126,4127,4166,4167,4391,4404,4522,4524,4634,4636,4652,4657,4658,4659,4661,4671,4675,4713,4763,4880,4881,4892,4944,4951,4952,4953,4954,4956,4957,4971,4972,4973,4974,4980,5002,5009,5010,5011,5031,5032,5075,5107,5128,5133,5134,5145,5151,5158,5167,5193,5201,5204,5205,5206,5209,5210,5211,5212,5214,5223,5240,5277,5278,5279,5280,5291,5292,5293,5294,5296,5298,5300,5315,5324,5342,5344,5392,5393,5394,5396,5398,5399,5400,5402,5403,5404,5405,5407,5408,5409,5410,5414,5417,5435,5436,5441,5443,5444,5449,5455,5462,5477,5478,5517,5519,5541,5586,5588,5589,5591,5592,5606,5617,5618,5619,5629,5630,5632,5653,5669,5670,5712,5714,5720,5732,5750,5757,5761,5765,5766,5767,5777,5778,5789,5790,5800,5806,5815,5816,5818,5839,5840,5841,5842,5867,5870,5871,5872,5873,5874,5891,5925,5926,5955,5956,5957,5966,5985,6013,6014,6015,6016,6020,6021,6024,6025,6079,6087,6328,6358,6444,6445,6446,6451,6454,6455,6456,6520,6521,6522,6523,6526,6529,6531,6548,6674,6730,6786,6883,6885,6912,6913,6922,6923,6924,6925,6926,6929,6930,6940,6948,6949,6965,6978,6984,6985,6988,6995,6998,6999,7011,7012,7013,7016,7302,7330,7335,7339,7361,7363,7368,7371,7373,7374,7378,7424,7436,7491,7493,7494,7495,7509,7513,7516,7525,7572,7573,7574,7575,7577,7586,7587,7589,7591,7595,7624,7625,7626,7627,7628,7629,7634,7640,7650,7659,7663,7666,7667,7671,7845,7882,7902,7952,7967,8018,8187,8244,8311,8522,8546,8557,8561,8684,8739,8741,8745,8746,8751,8752,8756,8759,8761,8765,8766,8769,8770,8771,8773,8776,8777,8784,8789,8790,8791,8805,8806,8813,8815,8816,8820,8982,8983,9014,9018,9022,9027,9054,9067,9069,9071,9072,9078,9082,9099,9101,9110,9114,9115,9116,9117,9120,9121,9122,9123,9124,9132,9133,9135,9138,9139,9141,9143,9144,9145,9146,9153,9155,9156,9157,9162,9166,9167,9168,9170,9172,9176,9178,9182,9186,9197,9202,9204,9207,9215,9217,9218,9219,9234,9236,9239,9242,9245,9246,9250,9266,9269,9270,9273,9274,9275,9277,9278,9279,9280,9282,9287,9291,9295,9305,9317,9320,9321,9324,9333,9334,9335,9336,9338,9348,9354,9355,9356,9365,9369,9370,9371,9375,9380,9381,9389,9396,9397,9400,9402,9405,9408,9410,9411,9415,9416,9417,9419,9421,9422,9424,9433,9454,10152,10434,10509,10523,10543,10560,10946,10950,10954,10955,10956,10958,10983,10987,11086,11087,11090,11117,11133,11134,11136,11138,11142,11171,11183,11228,11258,11262,11272,11315,11321,11322,11331,11333,11335,11336 |
| app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt `335ff249a7eb21f5cf44a53491383b162edba09d` | 2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26,27,28,30,43,45,47,49,50,51,52,53,54,55,79,83,120,124,180,181,182,185,254,255,259,275,276,292,293,312,313,342,343,347,351,352,353,354,400,401,402,403,409,411,477,478,479,480,486,488,489,493,494,503,603,609,620,622,623,630,780,786,788,814,818,824,825,826,827,1496,1501,1502,1505,1506,1514,1541,1691,1698,1719,1721,1722,1723,1724,1726,1877,2711,2713,2714,2717,2718,2725,2727,2982,2983,2984,2985,2990,3059,3060,3064,3071,3075,3083,3155,3163,3261,3276,3318,3324,3338,3358,3389,3420,3459,3465,3472,3473,3496,3507,3520,3523,3524,3527,3529,3530,3542,3544,3546,3568,3573,3575,3581,3583,3783,3784,3785,3894,3895,4089,4090,4091,4092,4093,4094,4095,4096,4097,4099,4100,4101,4102,4103,4104,4106,4107,4108 |
| business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ReceivedGreetingsTaskFlowController.kt `c3661775ef5464a4e737019ce11c91f019f6b699` | 1,6,7,8,12,13,14,22,26,37,38,39,52,54,55,56,79,83,84,85,88,89,115,117,120,121,122,125,126,130,131,133,136,137,141,142,143,165,168,171,172,174,179,183,202,206,207,217,221,222,233,234,235,236,242,243,244,245,246,289,290,305,333,335,337,339,341,353,360,361,362,363,364,365 |
| business/src/main/kotlin/com/freedom/features/aireply/integration/paired/AiReplyTaskOwnership.kt `61aa8975e595371c08bc193637f25b8dced1fc69` | 47,53,56,59,60,86,87,90,91,92,93,132,134,135,136,137,138,142,145,151,152,153,155,190,195,201,204,208,209,210,211 |
| app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsWorkflow.kt `86154ce0f7259e28e29561ee69de109dbd3f80eb` | 1,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26,27,28,29,30,31,32,43,44,45,46,47,48,49,50,51,52,68,70,97,101,157,158,159,162,163,199,200,201,205,206,208,211,219,230,233,245,249,250,252,256,257,258,259,261,262,263,264,267,268,271,272,273,274,275,276,278,282,283,284,286,287,289,297,298,299,300,301,302,303,305,306,307,308,309,316,317,318,319,320,321,322,323,324,325,326,327,328,329,330,331,332,334,335,336,337,340,341,342,344,348,349,353,354,358,359,360,361,362,363,364,365,366,367,368,369,370,372,373,374,375,376,377,378,379,380,381,383,385,405,406,421,424,426,427,431,434,436,438,440,446,449,451,452,453,454,455,456,457,458,460,461,462,470,471,472,473,474,479,480,481,486,487,495,496,497,498,499,500,501,504,505,506,514,516,517,518,519,521,522,535,539,540,541,544,545,547,551,552,556,557,558,559,560,566,571,572,574,575,577,579,580,581,582,583,585,597,598,599,600,601,602,603,608,609,610,612,613,618,623,627,628,630,634,642,643,644,649,651,658,659,661,665,666,668,673,679,681,682,683,684,685,689,692,693,694,695,696,698,702,704,709,710,711,713,714,715,717,723,728,731,733,734,735,736,737,739,744,746,748,749,750,752,754,757,762,763,764,765,766,767,769,771,772,773,774,776,777,778,780,785,788,793,801,802,803,805,808,813,814,816,821,823,824,827,830,832,833,835,838,840,844,845,849,852,854,861,866,867,868,869,870,871,873,874,875,879,880,881,882,884,902,905,906,907,911,912,913,914,915,918,919,922,923,926,934,935,936,937,938,939,946,951,952,953,958,959,960,961,962,965,966,970,971,974,975,979,983,998,1000,1007,1008,1013,1015,1018,1019,1023,1024,1025,1026,1027,1029,1033,1037,1043,1048,1061,1065,1066,1067,1068,1071,1078,1079,1091,1105,1106,1110,1117,1120,1124,1125,1128,1129,1131,1136,1142,1143,1144,1145,1146,1148,1149,1156,1159,1160,1161,1164,1170,1177,1179,1183,1193,1195,1196,1197,1206,1207,1209,1211,1212,1213,1214,1217,1218,1219,1220,1223,1230,1238,1242,1243,1250,1255,1256,1258,1259,1262,1263,1266,1267,1268,1269,1275,1281,1283,1284,1288,1289,1291,1292,1293,1294,1296,1297,1303,1304,1305,1308,1309,1310,1311,1322,1325,1331,1333,1334,1340,1342,1343,1345,1349,1354,1360,1361,1362,1365,1370,1381,1385,1396,1404,1412,1413,1414,1416,1417,1420,1421,1422,1424,1425,1429,1430,1434,1435,1436,1443,1444,1446,1450,1452,1456,1460,1461,1464,1465,1466,1470,1473,1500,1504,1507,1510,1514,1523,1524,1525,1529,1531,1543,1548,1555,1560,1567,1568,1569,1570,1573,1576,1582,1584,1587,1590,1593,1596,1599,1602,1605,1612,1618,1626,1631,1634,1638,1639,1640,1641,1642,1643,1646,1650,1652,1657,1664,1666,1667,1669,1670,1676,1680,1683,1688,1690,1692,1697,1703,1704,1711,1712,1717,1725,1727,1732,1733,1734,1737,1738,1740,1742,1744,1745,1748,1749,1750,1754,1755,1756,1757,1766,1769,1776,1778,1782,1783,1784,1785,1791,1793,1794,1795,1796,1797,1799,1805,1806,1807,1808,1810,1817,1818,1819,1821,1822,1823,1824,1826,1829,1834,1835,1836,1837,1838,1842,1843,1844,1845,1846,1848,1851,1856,1857,1862,1863,1865,1871,1875,1877,1883,1888,1890,1898,1900,1901,1902,1904,1906,1907,1913,1914,1916,1920,1924,1925,1928,1930,1931,1933,1934,1942,1945,1948,1949,1950,1951,1953,1954,1961,1963,1964,1968,1969,1974,1978,1979,1986,1988,1990,1991,1992,1997,1998,1999,2000,2005,2009,2010,2011,2012,2014,2015,2016,2020,2023,2026,2029,2035,2036,2041,2045,2046,2048,2050,2053,2055,2056,2057,2058,2059,2060,2064,2067,2068,2073,2074,2078,2081,2082,2086,2087,2092,2111,2119,2121,2125,2127,2137,2140,2148,2150,2158,2162,2166,2173,2174,2182,2186,2187,2188,2191,2194,2195,2196,2201,2205,2212,2213,2214,2215,2216,2217,2225,2232,2233,2234,2235,2236,2237,2238,2241,2242,2243,2244,2245,2246,2247,2248,2249,2251,2255,2261,2263,2264,2265,2267,2268,2269,2272,2273,2278,2279,2280,2286,2287,2296,2298,2301,2302,2309,2311,2318,2320,2321,2323,2324,2325,2328,2329,2335,2336,2337,2338,2339,2350,2357,2358,2359,2360,2361,2362,2363,2364,2365,2366,2367,2368,2369,2375,2381,2383,2384,2385,2388,2390,2398,2399,2400,2406,2408,2409,2410,2411,2412,2416,2417,2418,2420,2428,2429,2431,2432,2433,2435,2440,2441,2449,2451,2454,2455,2457,2461,2462,2468,2469,2470,2471,2473,2479,2481,2484,2485,2487,2491,2492,2502,2504,2506,2513,2517,2521,2523,2526,2528,2530,2545,2548,2554,2571,2573,2574,2575,2576,2577,2578,2579,2580,2581,2582,2583,2584,2587,2588,2589,2590,2591,2592,2593,2594,2595,2604,2606,2607,2610,2611,2612,2614,2620,2621,2622,2623,2626,2629,2630,2633,2637,2639,2640,2641,2644,2649,2650,2651,2652,2655,2656,2657,2660,2664,2673,2677,2679,2685,2690,2691,2693,2694,2697,2698,2701,2704,2706,2708,2709,2713,2715,2716,2719,2727,2731,2735,2736,2739,2740,2742,2743,2744,2753,2756,2758,2759,2769,2770,2771,2772,2773,2776,2785,2795,2797,2799,2801,2802,2803,2805,2806,2811,2813,2814,2816,2818,2819,2822,2823,2830,2831,2832,2835,2836,2837,2844,2845,2852,2856,2859,2863,2864,2869,2871,2872,2879,2883,2884,2886,2888,2890,2893,2896,2897,2903,2904,2905,2907,2908,2912,2915,2918,2919,2920,2922,2934,2940,2941,2942,2943,2944,2945,2946,2947,2948,2951,2952,2955,2956,2958,2966,2969,2973,2979,2983,2987,2991,2992,2994,2995,2996,3004,3005,3008,3009,3011,3012,3013,3014,3015,3016,3019,3020,3021,3022,3023,3024,3029,3030,3031,3032,3033,3034,3035,3036,3038,3039,3043,3045,3046,3049,3050,3063,3065,3066,3067,3068,3069,3071,3073,3074,3076,3077,3078,3079,3080,3081,3082,3083,3084,3087,3088,3089,3093,3094,3095,3096,3097,3099,3100,3101,3105,3106,3111,3112,3113,3114,3115,3116,3117,3118,3119,3122,3127,3128,3129,3130,3131,3136,3137,3138,3139,3140,3141,3142,3143,3147,3148,3149,3152,3154,3155,3156,3158,3161,3162,3165,3166,3168,3169,3171,3174,3175,3177,3183,3184,3194,3195,3196,3198,3203,3205,3215,3217,3220,3222,3223,3227,3228,3229,3231,3232,3235,3236,3237,3238,3239,3240,3241,3244,3245,3246,3247,3250,3253,3254,3260,3265,3268,3269,3270,3271,3273,3274,3276,3277,3280,3281,3285,3291,3294,3295,3297,3300,3303,3304,3305,3306,3309,3313,3315,3316,3317,3338,3339,3341,3342,3343,3346,3348,3350,3351,3352,3354,3355,3358,3360,3361,3364,3366,3367,3372,3373,3374,3375,3377,3379,3383,3386,3388,3389,3391,3396,3400,3401,3408,3411,3412,3413,3414,3417,3420,3421,3423,3426,3427,3428,3429,3430,3431,3432,3433,3434,3435,3436,3441,3445,3446,3449,3450,3452,3454,3459,3463,3468,3470,3478,3480,3482,3491,3492,3493,3494,3495,3496,3497,3499,3502,3505,3513,3516,3517,3518,3519,3523,3527,3530,3536,3537,3538,3540,3541,3544,3548,3556,3557,3558,3559,3560,3561,3562,3563,3564,3573,3578,3579,3580,3581,3582,3584,3585,3586,3587,3589,3590,3591,3593,3594,3595,3597,3598,3599,3603,3608,3617,3622,3625,3627,3628,3632,3635,3640,3643,3644,3645,3648,3661,3662,3663,3664,3666,3667,3668,3669,3671,3672,3673,3674,3677,3678,3681,3682,3684,3685,3688,3689,3690,3691,3693,3695,3697,3698,3699,3700,3704,3705,3707,3712,3716,3720,3732,3743,3747,3750,3751,3752,3755,3757,3760,3765,3770,3771,3772,3773,3774,3775,3778,3779,3782,3784,3785,3789,3792,3793,3795,3797,3798,3799,3802,3805,3812,3815,3818,3820,3827,3831,3832,3836,3842,3852,3857,3858,3859,3860,3861,3862,3863,3864,3865,3866,3867,3868,3869,3875,3876,3877,3880,3882,3888,3889,3891,3892,3893,3894,3896,3897,3901,3903,3905,3908,3912,3913,3915,3924,3925,3926,3927,3936,3939,3941,3943,3947,3949,3950,3952,3953,3956,3963,3964,3973,3975,3976,3981,3983,4010,4011,4018,4024,4025,4027,4053,4054,4078,4080,4083,4085,4087,4090,4094,4095,4107,4120,4121,4122,4128,4130,4131,4133,4135,4146,4147,4148,4150,4158,4159,4169,4175,4176,4177,4186,4187,4199,4205,4206,4207,4218,4219,4222,4223,4224,4227,4230,4236,4243,4246,4247,4248,4250,4251,4258,4259,4260,4264,4267,4270,4273,4277,4279,4281,4286,4287,4290,4317,4339,4340,4363,4383,4384,4387,4391,4393,4395,4397,4411,4415,4420,4426,4429,4432,4433,4435,4436,4439,4440,4441,4442,4444,4445,4446,4457,4458,4459,4461,4464,4465,4468,4469,4470,4472,4480,4483,4484,4485,4486,4489,4490,4491,4492,4499,4500,4501,4502,4503,4504,4514,4515,4517,4518,4519,4523,4525,4528,4534,4546,4561,4563,4570,4573,4580,4589,4592,4593,4597,4604,4605,4607,4612,4614,4615,4617,4624,4625,4632,4641,4642,4643,4650,4659,4660,4661,4662,4669,4670,4671,4674,4689,4690,4691,4693,4694,4695,4697,4698,4699,4700,4701,4702,4703,4704,4705,4707,4708,4709,4710,4711,4712,4713,4715,4718,4719,4720,4721,4733,4735 |
| app/src/main/java/com/freedom/app/AppCompositionRoot.kt `298e23f97a76cca4dd6786752bd2e1a47c4121a8` | 2,3,4,5,6,51,52,104,134,137,202,203,205,206,217,221,222,405,410,418,427,428,433,436,438,439,440,445,447,490,508,513,515,573,574,576,577,836,837,840,846,850,862,872,873,953,954,957,960,965,967,973,980,983,1026,1027,1078,1079,1082,1083,1093,1094,1095,1104,1105,1110,1112,1129,1130,1135,1136,1177,1202,1204,1279,1302,1329,1330 |
| business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/recovery/ReceivedGreetingsCheckpointVerification.kt `6f0d78655cb224c8a4413bb80ece2b452fef750c` | 1,2,3,10,28,37,38,42,47,60,67,70,77,179,180,190 |
| business/src/main/kotlin/com/freedom/features/aireply/policy/AiReplyPolicyRegistry.kt `369de5cf0cfe2ba6a27a03543dda8d4bd3ab0657` | 2,13 |

### 6.2 跨文件实际同名消费者

在本阶段直接读取的8个生产文件中精确词面定位；同名命中含声明/注释，非语义调用图。

| 符号 | 实际文件与行 |
|---|---|
| `deferGreetingSendForManualReturn` | AppCompositionRoot.kt:1177 |
| `onGreetingDraftConversationObserved` | AppCompositionRoot.kt:1078 |
| `verifyGreetingPreSendModelFailure` | AppCompositionRoot.kt:1129 |
| `onGreetingModelFailureDeferred` | AppCompositionRoot.kt:1135 |
| `receivedGreetingsCheckpointRepository` | AppCompositionRoot.kt:1202 |
| `receivedGreetingsRecoveryScheduleRepository` | AppCompositionRoot.kt:221,1204,1302 |
| `greetingNoReplyCompleted` | AppCompositionRoot.kt:1104 |
| `onVerifiedGreetingEntryRouteRecheck` | AppCompositionRoot.kt:1026 |
| `onRecoveredGreetingSendTransaction` | AppCompositionRoot.kt:1110 |
| `observeReceivedGreetingsPageForUnifiedValidation` | ReceivedGreetingsTaskFlowController.kt:171 |
| `suspendedPrivateRecovery` | AiReplyTaskOwnership.kt:88,96,100 |
| `receivedGreetingsCheckpointForUnified` | ReceivedGreetingsCheckpointVerification.kt:37 |
| `receivedGreetingsCheckpointRestoreSource` | ReceivedGreetingsCheckpointVerification.kt:38 |
| `captureGreetingPreSendOutgoingKeys` | AppCompositionRoot.kt:965 |
| `isReceivedGreetingsRecoveryPending` | AppCompositionRoot.kt:574 |
| `isVerifiedGreetingsNavigationPending` | AppCompositionRoot.kt:439 |
| `requestPairWake` | AiReplyTaskOwnership.kt:164 |
| `onModelNoSendTerminal` | AppCompositionRoot.kt:956,957 |
| `onPreSendModelFailure` | AppCompositionRoot.kt:951,954 |
| `reset` | ReceivedGreetingsTaskFlowController.kt:161,177,194；AiReplyTaskOwnership.kt:18,211；MomoReceivedGreetingsWorkflow.kt:496,503,975,1569,1639,1797,1953,1971,2059,3015,3016,3742,3818,3861,3862,4107,4130,4435,4459,4465,4485,4491,4501,4698,4699,4703；ReceivedGreetingsCheckpointVerification.kt:196 |
| `ownsTask` | ReceivedGreetingsTaskFlowController.kt:84,157,199,214,234,244,254,287,299,328 |
| `requestPageRouteObservation` | AppCompositionRoot.kt:508 |
| `schedule` | ReceivedGreetingsTaskFlowController.kt:95,96,98；ReceivedGreetingsCheckpointVerification.kt:61,113,119,198,199 |
| `sessionComponents` | MomoReceivedGreetingsWorkflow.kt:200,258,2240,2851,3143,3173,3185,3233,3776,3837,4039,4065,4734 |
| `inspectGesturePageReadiness` | AppCompositionRoot.kt:591,594 |
| `inspectUnifiedEntryPage` | AppCompositionRoot.kt:412 |
| `attachAiPersonalVisitNavigation` | AppCompositionRoot.kt:1328 |
| `currentAiPersonalVisit` | MomoReceivedGreetingsWorkflow.kt:3505 |
| `inspectChatPage` | MomoReceivedGreetingsWorkflow.kt:1364,1409 |
| `requestContactIdentityCapture` | MomoReceivedGreetingsWorkflow.kt:3172 |
| `close` | AppCompositionRoot.kt:719,782,1298 |
| `receivedGreetingsPagePort` | AppCompositionRoot.kt:983 |
| `receivedGreetingsWorkflow` | AppCompositionRoot.kt:983 |
| `greetingIdentityChildCurrent` | MomoReceivedGreetingsWorkflow.kt:3227 |
| `recordMomoNavigationEvidence` | MomoReceivedGreetingsWorkflow.kt:395,1611,4073 |
| `lastMomoNavigationEvidenceAtMs` | MomoReceivedGreetingsWorkflow.kt:304,4722 |
| `isReceivedGreetingsListConfirmed` | MomoReceivedGreetingsWorkflow.kt:341,627,658,1930,2966 |
| `isReceivedGreetingsListStructureVisible` | MomoReceivedGreetingsWorkflow.kt:284,449,474,579,634,651,693,731,958,2431,2451,2481,2966,2983,2996,3291,3688,3891 |
| `ReceivedGreetingsPolicy` | AiReplyPolicyRegistry.kt:2,13 |
| `ReceivedGreetingsPagePort` | ReceivedGreetingsTaskFlowController.kt:6,54；MomoReceivedGreetingsWorkflow.kt:162,199 |
| `AiReplyObservationRuntime` | AppCompositionRoot.kt:104,973,980 |
| `MomoReceivedGreetingsWorkflow` | MomoReceivedGreetingsWorkflow.kt:199 |

## 7. 阶段结果及未闭合项

53/53混合声明锚点已核对；17条原分支合同重新锚定；82项原Runtime特殊成员逐名定位、映射及旧位处置；28个W宿主成员定位；20类外部接入裁决。8个定向生产文件读取成功。原30个专属目标不重复施工，1059条旧退役台账保留；不机械标记 PASS。

未建立本地 checkout、未运行编译/CI/真机，未取得原 /tmp 删除日志/patch。本轮未完成仓库所有生产反向引用、测试/工程/动态引用的逐项精确断接、两大混合方法所有间接闭包及编译级参数列表。以上不是可直接执行完整施工清单；S4-R3 必须在原定阶段内补齐缺项与静态反证，若无法核销须保留 BLOCKED，不交给 Codex 自行推理。正式 PP-DEV 保留招呼功能，不执行删除模拟。
