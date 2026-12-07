# BIR-01｜收到的招呼业务独立化正式施工任务书（R2-08）

> **后续施工入口更新（2026-12-07，用户授权）**：S1–S3及原S4历史施工记录保留。当前剩余施工唯一入口为 [BIR-01-S4-REMAINING-IMPLEMENTATION-TASK.md](BIR-01-S4-REMAINING-IMPLEMENTATION-TASK.md)，准入裁决见 [S4-R3-03修订报告](BIR-01-S4-R3-03-FINAL-RETIREMENT-ADMISSION.md)。本书原有“连续S1至S5”及“S4 CI通过直接进入S5”的流程，在剩余任务中由“连续S4-A/S4-B → Chat施工复审 → 获批后S5”替代；原技术约束、验证入口、历史证据及最终完成定义继续有效。不重做S1–S3、不重复审计、不提前删除模拟。

设计冻结基线：PP-DEV `ab8fc2bba4f2e7f8111caaa9893038aade90ab3e`。本书为 R2-01～07 审计裁决的正式执行入口；R2-07 已 DESIGN_CLOSED / STATIC_REFERENCE_REVIEW_COMPLETE，构建及删除实验 NOT_RUN。R2-08 不再拆审计阶段。以下 S1～S5 是 Codex 实际施工批次，不是新增 R2 审计阶段。设计可作为施工输入，不代表实现或验收通过。

## 1. 唯一目标和授权边界

仓库 ttiaogou/FRDM，唯一正式施工分支 PP-DEV。收到的招呼保持正常启用。先将其实际复用的公共业务事务归位，再将招呼专属实现与状态收敛到专属目录，切流时同步退役旧实现。最终在隔离 worktree 验证：只删除招呼专属目录集合及登记的外部接入点，私聊、浏览、公共事务与安全、恢复、观测、历史数据仍可正常编译、运行和测试；不能靠关闭开关、空实现、补写业务或删除保护换取通过。正式 PP-DEV 不实际下线招呼。

本任务授权范围仅包括已裁决的招呼独立化、相关公共事务物理归位、必要的接入解耦、旧位置退役及等效测试/工程引用迁移。不同时实施私聊独立化、HTA 其它项或全仓重构。禁止改变既有九 Gradle 模块和依赖方向、页面指纹结构、手势算法/参数/时序、业务流程、默认配置、持久化 schema、统一入口、安全断言。不得修改 AGENTS.md 和规则分片、不得降低门禁。允许按台账移除被替代的旧代码位置（不等于删除有效功能或测试）；未登记的其它删除须报告。新增文件仅限裁决的迁移落点及必要窄契约，不建第二协调器、管理器、锁、租约、计数、状态机、调度器、OCR flight、手势入口、归档入口或常驻兼容转发层。遵守 B-10/B-29 最新安全裁决。

## 2. 施工依据及冲突优先级

施工前完整阅读 AGENTS.md、00 强制约束、按需规则 02、03、04、05、06、07、09、10、11、12、13、14、15，以及对应治理四件套、业务回归保护规范；以当前有效规范为上位约束。
在 docs/tasks/active/ 下按下列顺序使用已有资料，不重新执行全仓分类：

| 材料 | 用途 |
|---|---|
| BIR-01-R2-CHAT-DISPOSITION.md 最终收尾第1～5节 | 最终源锚点、B-29、53个混合主干切线、状态及最终裁决；覆盖旧 PARTIAL 标记 |
| BIR-01-R2-02-NAVIGATION-POPUP-DESIGN.md / SYMBOL-DISPOSITION.tsv | 公共导航、弹窗 |
| BIR-01-R2-03-PROFILE-IDENTITY-DESIGN.md / SYMBOL-DISPOSITION.tsv | 公共资料、身份、个人动态 |
| BIR-01-R2-04-READ-OCR-SESSION-DESIGN.md / SYMBOL-DISPOSITION.tsv | 共享读取、OCR、会话 |
| BIR-01-R2-05-REPLY-SEND-DESIGN.md / SYMBOL-DISPOSITION.tsv | 公共 AI、草稿、发送 |
| BIR-01-R2-06-HANDOFF-RECOVERY-DESIGN.md / SYMBOL-DISPOSITION.tsv | 恢复、观察、租约接缝、配对集成 |
| BIR-01-R2-07A-HOST-PORT-INTEGRATION.md、BIR-01-R2-07B-BRANCH-CUTOVER.md、BIR-01-R2-07B-RUNTIME-BRANCH-CLOSURE.md、BIR-01-R2-07B-02-RECOVERY-SAMPLE-INTEGRATION.md | 原混合宿主分支、接口、锁、顺序及回调的具体切割合同 |
| BIR-01-R2-07B-BRANCH-CAPTURE.tsv / PORT-CONSUMERS.tsv / INTEGRATION-REFERENCES.tsv | B01～B17 分支、原捕获参数、消费者及组合位置 |
| BIR-01-R2-07-EXCLUSIVE-TARGETS.tsv / HOST-SYMBOL-INDEX.tsv / PRODUCTION-REFERENCES.tsv | 专属文件、旧宿主及源码引用索引 |
| BIR-01-LEGACY-RETIREMENT.tsv | 1059条设计裁决，含保留项；逐条登记实际处置，不重复迁移同一符号 |
| BIR-01-BUSINESS-INTEGRATION-MANIFEST.tsv | 20类正式接入/未来断接白名单的源依据 |
| BIR-01-R2-07-FIXTURE-REFERENCES.tsv / ENGINEERING-REFERENCES.tsv、BIR-01-ACCEPTANCE-MATRIX.tsv | 测试/规则精确改接及 ACC-01～14 验收 |
| R1、分类基线、依赖表和 NONPROD 台账 | 溯源，不覆盖上述最新裁决 |

表中缩写 B=business/src/main/kotlin/com/freedom/features/aireply/；A=app/src/main/java/com/freedom/adapters/social/momo/。同名 SYMBOL-DISPOSITION 等文件必须使用对应完整 BIR-01-R2-xx 前缀。以现行源码真实声明和引用为锚点，不机械依赖历史行号。历史测试路径/冻结证据不冒充活动入口。相同目标只执行一次。

冻结冲突：① R2-07 最终裁决覆盖 07A/B 的 OPEN/PARTIAL、R1 旧整文件归属。119 共享 list fingerprint 永久保留；130 测试专用策略移位且保留八项原测试，不激活新生产行为。② 私聊专项未来目录 `features/privatemessages/` 保留其原计划，本次不迁移私聊专属文件；G 路径使用本专项明确目标 `features/aireply/receivedgreetings/`；共同事务统一使用本书 B/shared 和 A/shared 目标，私聊专项未来必须复用这些实际落点，不得再次复制。③ R2-05 对 R2-04 的读、draft、重试状态归属修正优先；R2-07 对 R2-06 的 AiReplyTaskYieldReason 共享归位修正优先。④ 现行 B-29 结构确认、cardListRequest、window/command/target signature 及安全保护优先于旧 Activity 条件。⑤ 设计中“未来下线时重新实现 lease 门面”的描述不得留为删除实验前置工作，按下节在正式施工时消除该依赖；共享租约权威和私聊独立运行能力先具备，再接配对。

## 3. 目标物理边界和必要接缝

- B/shared/{popup,personalvisit,read,session,reply,recovery,task}/：已裁决的公共业务事务/合同；A/shared/{navigation,popup,profile,page,read,session,reply}/：既有唯一平台执行实现与真实页面证据。按各设计表实际目标归位，不为目录齐整新建空目录或移动已有基础能力。ContactIdentityManager、ConversationRepository、统一恢复、手势、授权等原权威不重建。
- B/receivedgreetings/（含 observation/recovery/ports/policy 等已裁决子目录）；A/receivedgreetings/（含 sample）；app/src/main/java/com/freedom/data/social/momo/receivedgreetings/：招呼独占业务逻辑、平台执行、数据持久化。ReceivedGreetingsTaskFlowController 等原父事务、MomoReceivedGreetingsWorkflow 同一实例承接旧专属状态，禁止新旧并行。
- B/integration/paired/：私聊↔招呼的实际配额切片、唤醒、交接与暂存恢复，不是公共业务事务，不持有第二份租约；保留其它业务单独运行能力。AiReplyTaskYieldReason 按最终裁决归 B/shared/task/。现有 AiReplyTaskOwnership 内的唯一 TaskExecutionController delegate 及 beginRun/claim/owns/activeTaskId/release/releaseCurrent/reset 七方法提取成 B/shared/task/AiReplyTaskLeaseOwner.kt 实现现有设计 AiReplyTaskLeasePort，原构造参数、原 delegate 及 null 测试合同不变；唯一 composition 构造一次，两个 controller 和 runtime 消费该实例。paired owner 只消费该实例及现有配额/配对状态，原 lease 方法改接或取消转发，无第二 delegate。私聊已验证回执/私聊 cursor 等单业务权威不移入 G，配额切片仅在原配对接入存在时触发原交接；不允许无 G 注册时把配额上限当作私聊停止条件。将 G 专属端口、paired callbacks、route/policy/watcher 等依赖留在明确的组合接入边界，不能让 shared owner 直接导入 G 实现；无 G 接入时回到原私聊单业务路径，未提供专属能力必须拒绝该能力而非默认成功。禁用路径不得改变有 G 注册的正常行为。B/integration/paired 内纯配对对象纳入未来退出接入清单，不能保留活动 G 依赖；公共 lease、私聊实际权威不得随之删除。
- ChatPagePort 仅保留普通页面/工作区合同；原招呼方法、三类状态以及全部 overload 按 07A 迁到 ReceivedGreetingsPagePort。共享读取/导航/身份等通过原中性合同，专属方法由 G flow/workflow 实现。共享 Runtime、Adapter、Components、SampleStore 只保留真实公共职责及明确的外部接入，不保留 G 实现体。专属可选接入在组合处设立，缺失时无招呼调度、路由、写入、回调、恢复和归档生产者；绝不以默认 true、伪回执或空执行伪造通过。
- 共享只读第三方页面识别、拒绝误写、旧历史解码和 JSON schema 不是活跃业务接入，不能随 G 删除。保留原身份/读取/发送/恢复的运行代次、锁、独立访问实例及原样本同步 monitor。

## 4. 开始执行及连续施工规则

检查本地 Git 仓库，有则复用，无则克隆；确认 origin=ttiaogou/FRDM、PP-DEV、工作区干净、fetch 并仅 fast-forward、记录 HEAD。禁止覆盖未提交修改、切错分支、reset/force push。对冻结基线至 HEAD 的实际 diff 做定向核对，仅重定位受影响锚点；不再启动全仓 R1/R2 重审。确认当前有效 CI 基线；优先使用该确切 HEAD 已通过的完整 CI 证据并执行受影响的原有回归，缺失时运行相同入口。

从 S1 连续施工到 S5，无阶段间人工确认、无只完成部分即停止交付。每阶段是一批完整的生产实现、消费者、旧位退役、测试与检测接线，原则上一阶段一个原子提交；不得按文件/符号分散提交。可在阶段内部多次本地修改与验证。若前置接缝必须同批才能构建，在所属阶段一次完成最小接缝，记录后续阶段无需重做；不得推送不可编译的中间版本。每阶段提交前检查完整 diff、逐条标记台账、执行现有本地验证；推送后查该 commit SHA 对应的 Freedom CI，等所有适用 job 终态通过，再进入下一阶段，避免 cancel-in-progress 取消前阶段验证。CI 失败先定位根因，在同一阶段修复和复验；不得改期望、跳过测试、降低规则、盲重跑或强推。已推送失败提交如必须修复，只允许同一阶段整批纠正提交并记录原因，不视为新阶段。外部并发提交先同步及定向核验，不覆盖别人工作。

允许 Codex 做正常工程判断：实际签名、可见性、import、局部控制流及回调捕获、编译失败、测试失败、引用接线、同一语义的技术表达。不得重新裁决公共/专属归属、改变原业务安全行为或扩大范围。仅遇到真正不可等价实现、规则冲突、权限/工具阻塞或缺失关键证据时记录具体源位置、影响和已尝试方案；在不破坏阶段原子性的前提下继续其它可完成工作，不反复发问，不伪报通过。

## 5. 正式施工批次

### S1 公共导航、弹窗、资料页与身份/个人动态归位
执行 R2-02 NAV/POP、R2-03 PRF 全部已裁决条目和最终台账修正。原 MomoNavigationController、findPageReturnTarget/submitPageReturn、稳定样本及重试 gate、MomoPopupInspector/候选/证据、ProfileCapture、MomoPlatformIdentityParser、公共详情头像目标/锚点/滑动读取/返回、PersonalDynamicVisit 及共同契约迁目标。G 专属匹配器、卡片策略、row hash 等只做必要的同批切割；公共第三方列表 fingerprint 留 shared/page。浏览独有主动弹窗关闭调度及附近遍历不搬入共享。保留 B-29 前景卡片与列表返回最新结构保护、原两种超时、独立状态实例。将原物理返回和 profile 共享声明旧路径同批退役，所有实际消费者、原测试及工程检查改接。
门禁：ACC-02/03/08/09/10；MomoIdentityProfileRecoveryTest、MomoPageObservationProtectionTest、既有 profile/gesture/popup/浏览黄金及 architecture page/gesture/ownership checks。完成全阶段 CI 后进入 S2。

### S2 公共消息读取、OCR、会话、AI、草稿与发送归位
执行 R2-04 RD/SES、R2-05 RP，R2-05 修正优先。移动现有 AiReplyPageReadCoordinator、ChatMessageReadCoordinator、平台 reader/OCR、共享 session extractor/policy、AiReplyDraftCoordinator、MomoDraftInputController、MomoDraftTransactionController、MomoSendControlEligibility 等原唯一实现；原 ledger、schema、source hash 与持久字段保留。latestGreetingMessageBatch、binding、current-only 策略与独立重试 lane 回到 G 父事务；私聊真实状态留原 TraversalTaskExecutor。中性 ReplyOriginPolicy/ReplySourceEvidence 按 R2-05 接现有 registry，不新增 I/O 或调度。B06～B14 读取、OCR、draft、send proof 的共享调用与招呼专属分支按已裁决切线改接，原早退和 late callback 保护不变。发送未知仅只读确认，持久 journal 未成功不得返回/计数。保持一个 read/OCR flight、一个 draft/send owner、原 visit/run/lease、segment、dedupe。
门禁：ACC-01/02/04/05/08/09/11；私聊/招呼黄金、AI draft/receipt/persistence、OCR 正负例、架构 AI/entry/ownership。旧 read/reply 位置与被替代字段同批退役。全阶段 CI 通过后进入 S3。

### S3 公共恢复、观察、任务租约与配对接入归位
执行 R2-06 TR-01～04 及第3节租约独立接缝、R2-07 最新 watcher/recovery/routing 裁决。移动原共享 PageRecoveryVerificationGate、CheckpointVerificationWiring、AndroidRecoveryExecutionGate、MomoPageObservationCoordinator、AiReplyStartupReadinessCoordinator 等；单一 shared lease owner 保持唯一 delegate。配对 quota/wake/normal handoff/cross-task recovery 按原逻辑归 integration/paired，G checkpoint/verifier/route/watcher 随专属 owner，私聊检查点/返回状态留私聊真实 owner。现有 full/region/explicit scheduler、sessionTransitionTask 单槽、旧回调失效及回执计数原条件保持。B02/B03/B05 及 07B-02 路由恢复切线保持实际 return/claim 顺序，恢复不吞普通业务。先证明无 G 配对注册时私聊正常继续，不再依赖 G concrete owner 或重建 lease；正式注册下原两次有效回执、双样本、回执后交接全部保持。
门禁：ACC-01/05/06/07/08/09；private/greeting golden、BusinessTaskAuthorityProtectionTest、runtime protection、恢复/观察/entry authorization 检测。旧状态、转发、重复实现同批退役。全阶段 CI 通过后进入 S4。

### S4 招呼专属目录、混合宿主拆分与外部接入最终闭合
按 EXCLUSIVE-TARGETS 30 项（含130测试专用）和 LEGACY-RETIREMENT 最终裁决迁移余下完整文件，所有前阶段已经完成的条目仅核销、不重做。按 07A/B、B01～17、07B-02、主台账最终 B-29/采样/watcher 补充切割所有53项混合主干；现有 G flow/controller/executor 与单一 MomoReceivedGreetingsWorkflow 承接原逻辑。ChatPagePort 专属合同分离、AppCompositionRoot 构造/回调、RunSessionCoordinator/registry/route/policy/recovery/watcher/launch/persistence/diagnostic/source-export 接入按20类 manifest 实际改接。原 SampleStore 同一 monitor、runDirectory、签名、100上限、fd.sync、回滚、JSON keys、历史读写和唯一 ZIP 保持；专属 recorder 同一 run scope 内注册，未注册仅保留历史 schema 投影。删除所有已切流的旧 G 状态/方法体/旧包/旧 wrapper，不留永久 alias。shared/public 无 G 具体实现依赖；剩余外部引用必须属于明确可删除的接入点，精确登记文件+符号+原代码片段/配置项+断接动作及历史保留项。对20类接入细化为可直接执行的删除清单（不是类别名称或要求人工推理）；列出专属测试目录/纯 G 测试入口和混合测试中仅 G 场景的登记位置。
门禁：ACC-01～11、13/14；三条黄金闭环全部执行，原架构/业务契约不降低。LEGACY 台账每项明确 MOVED_RETIRED、KEEP_SHARED、KEEP_HISTORY、INTEGRATION_ONLY 或具体 BLOCKED；旧实现零活动引用、无未登记的 G 依赖。全阶段 CI 通过后进入 S5。

### S5 最终验收、隔离删除模拟及交付
以 S4 通过 CI 的准确 SHA 创建隔离临时 worktree，确认干净。不得在正式 PP-DEV 下线或提交删除模拟。严格执行 S4 的专属目录集合及逐符号外部接入删除清单（含纯 G 测试入口与 G 专属工程证据登记；保留其余真实断言）。先核实未决发送仅只读处理、失效旧租约/代次/回调及恢复计划的边界，再移除注册与目录。禁止修改公共算法、私聊/浏览业务实现、通用安全规则、共享历史 schema，禁止补写新的 replacement 实现来换取模拟通过；若发现新遗漏，回正式 S4 同阶段修正物理/接缝，完成 CI 后重新创建隔离副本，不在模拟中藏修复。记录完整删除 diff、文件/符号白名单、删除前后引用扫描和实际执行的测试报告。验证无 G admission、动作、writer、任务、定时器、回调、恢复、专属 sample producer；保留共享平台只读识别和旧历史 schema。私聊与浏览两黄金闭环、通用授权/手势/身份/读/OCR/发送/恢复/观测/持久化所有适用保护通过；本地执行完整适用 architecture 与六模块测试、双 APK 构建。正式三黄金门禁不动；隔离副本只解除纯 G 的运行要求，记录所有临时工程清单差异，不推送该副本。ACC-12 必须提供实际删除验证，不以静态扫描代替。需真机的原功能与安全验收列出实测或 NOT_RUN；无设备不得宣称真机通过或正式 APK 可交付。

在正式 PP-DEV 只提交最终施工证据/核销记录（维护本文件追加执行表及现有台账必要列，不创建每次运行独立文档），记录 S1～S5 SHA、CI run 链接、结果及删除实验真实报告、差异和残余风险。完成最终该提交的全部适用 CI，再报告；最终正式分支保留招呼功能。若没有合法删除后状态或其他业务不能独立运行，任务未完成，不得将“待验证”包装为 READY。

## 6. 每阶段 CI 与工程保护的明确执行入口

以实际 .github/workflows/android-build.yml 为准（若冻结后有授权变更，定向核对）：arch-guard 执行 `python3 -m unittest discover -s tools/architecture -p 'test_*.py' -v`、`python3 tools/architecture/verify_boundaries.py --root . --show-advisories` 及 XML 检查；test 执行 Gradle :business:test :core:test :gesture-core:test :gesture-runtime:test :app:testDebugUnitTest :ocr-plugin:testDebugUnitTest（CI 原 --rerun 等参数保持），再运行 verify_gesture_behavior_results.py、verify_business_results.py；build-freedom-apk 与 build-ocr-plugin-apk 分别执行 :app:assembleDebug、:ocr-plugin:assembleDebug 及现行签名和候选产物上传。每阶段须验证 exact head_sha，记录 job 终态与测试报告真实执行（不把 skipped、cancelled、未执行计为 PASS）。现行 PP-DEV push 的 CodeQL 和 publish-apks 是条件跳过，按 SKIPPED_BY_WORKFLOW 报告，不能为追求绿色修改触发条件、推送 PP/main 或宣称正式发布。正式候选与正式已验证 APK 区别保留。

根据 ENGINEERING-REFERENCES 原规则逐条 retarget，而非删除或放宽：test_ai_boundaries.py（来源、gateway、registry、history），test_entry_authorization.py（card/双样本/lease/窗口），test_gesture_safety.py（唯一 GestureApi），test_lifecycle_recovery.py/verify_boundaries.py（route/checkpoint、代次、OCR、顺序），test_responsibility_ownership.py（唯一 owner/专属瞬态及反向注入），test_page_observation.py（profile/settlement/窗口），test_observability.py（sample/run/node），test_engineering_delivery.py、verify_business_results.py、business_capability_evidence.json（真实黄金执行及文件登记）。同时迁移实际涉及的其他现有规则，不改历史冻结证据。路径谓词精确改目标、禁止泛化 regex 使其不再命中；每条原独立失败边界仍由原正负例和反向退化拦截。测试夹具按 FIXTURE-REFERENCES，双能力 fixture 明确实现 ChatPagePort 与 ReceivedGreetingsPagePort；原 default deny、原同步/异步回调、super 限定调用语义保留；所有原 Runtime 构造传入同一实际 fixture 实例及正确独立 port。禁止删测试、改断言结果、改成功阈值、改行为参数或加入跳过开关。仅在既有文件补充本次独立退出所需的缺失保护：未注册 G 无活动入口、私聊继续运行、旧 generation 拒绝、旧位置无重复 owner；复用已有检测器及黄金入口，不新增检测体系或随批扩张测试文件。退化注入仅本地临时改动，必须恢复，记录原检测真实拒绝。

## 7. 最终完成定义与报告

必须同时具备：公共事务归位且不反向依赖 G；30 项专属目标及所有混合专属分支完成；1059 条台账的处置可追溯（保留项不算删除）；20 类外部接入均精确化，实际无漏项；原实现迁移与旧位置退出同批完成；每阶段 CI 通过并最终通过；隔离删除模拟只靠目录+白名单断接且所有剩余业务有效；正式分支原三业务完整。真实构建、回归、删除模拟及真机证据不得混淆。最终输出简明表：阶段/提交 SHA/CI run/结果；新增、迁移、退役文件与原因；删除模拟实际 diff 与验证；未验证、已知风险及需人工真机事项。未达标明确 BLOCKED 或 NOT_RUN，禁止宣布完成。

### S1 实际施工检查点

- 已按 NAV/POP、PRF 归位公共导航、稳定返回确认、共享弹窗检查/证据、资料页身份解析与捕获、统一资料事务执行器、个人资料投影、个人动态事务协议；公共实现由原消费者接线复用。
- 招呼专属的返回目标匹配、卡片事实、行导航诊断、行/头像目标策略及行身份哈希已置于 app/.../receivedgreetings/ 专属目录；共享工具仅保留中性身份锚点和公共导航/资料执行实现。旧根目录策略与实现体已退役，调用方及原测试改接。
- S1 本地门禁：架构 unittest 315 项通过；verify_boundaries.py --show-advisories 通过；六模块 Gradle --rerun 回归通过；手势行为结果 25 项通过；业务能力证据 289 份报告、13 组能力通过；Android XML 解析与 git diff --check 通过。
- BIR-ACC-02/03/08/09/10 已记录本地实现证据，CI 待该阶段 SHA 推送后确认。真机页面返回验收尚未运行（NOT_RUN），不得视为设备通过。
- 下一位置：S1 原子提交 → 等待该精确 SHA 的完整 Freedom CI 终态；通过后进入 S2。

## 8. 执行记录（Codex 滚动维护）

| 阶段 | HEAD/commit | CI run | 实际状态 |
|---|---|---|---|
| S1 | `0b791d7a21de59121196b270abf45be27964ffad` | `47810085243` | CI 全部适用 job 通过；CodeQL/publish 条件跳过；设备返回验证 NOT_RUN |
| S2 | `e01939895af10364a6287b81ee3e09482f2357a4` | `47819067349` | 完整 CI 成功；私聊/招呼闭环通过，真机 NOT_RUN |
| S3 | `42ef2c2296831eccfa2cff9522106eedad001d82` | `47825843820` | 精确 SHA 的完整 CI 通过；真机恢复、观察及配对交接 NOT_RUN |
| S4 | `fc68faaed96e75cd89a64e9b16485a360168b94e` | [Freedom CI #47843634957](https://github.com/ttiaogou/FRDM/actions/runs/47843634957) | 适用 CI 全部成功：架构、六模块测试/行为证据、Freedom APK、OCR APK；CodeQL 与 publish 按 workflow 条件 SKIPPED |
| S5 | — | — | BLOCKED：隔离删除后 `:business:compileKotlin` 未通过；共享 Runtime 尚有招呼业务强耦合，不能按现有确切接入白名单合法完成删除及最终验收 |

设计冻结不等于生产实现完成；目前仅施工任务书。启动后按顺序连续执行，不逐阶段等待用户确认。


### S2 实际施工检查点（精确 SHA CI 已通过）

- 公共读取/OCR/会话证据/草稿/发送权威实现已迁至 `business/.../shared/{read,reply,session}/` 与 `app/.../shared/{read,reply,session}/`；原位置实现和平台读取方法体同步退役，Adapter 仅委托既有唯一 `MomoMessageAdapterComponents`。原 OCR 源树门禁（run、lease、window、textCapture、节点上限、时效）保留。
- `latestGreetingMessageBatch` 由现有 ReceivedGreetingsTaskFlowController 持有；私聊批次、稳定视觉失败、读草稿重试、OCR 恢复及模型重试由现有 PrivateMessagesTraversalTaskExecutor 持有；send-proof retry 移至既有 MomoPageObservationCoordinator。原 read coordinator 仅留共享 read/OCR flight、通用读重试、访问代次与诊断汇总。
- 回复来源类型移至招呼专属 `GreetingReplySource`；共享 `ReplyOriginPolicy` 通过现有注册策略区分私聊原访问链接和招呼绑定来源哈希。两业务的无回复完成事实收敛为原 draft owner 锁内按 task/visit/window 键控的集合；ledger/schema/source hash 未改变。
- 私聊专属会话选择策略和招呼入口边界/视口证据已分别从共享会话宿主移出；共享平台会话提取器保留共同页面事实。测试与架构检查已指向实际新 owner，没有删除断言。
- 本地验证：`:business:compileKotlin :app:compileDebugKotlin` 通过；六模块 Gradle `--rerun` 全部通过；架构测试 316 项通过；边界检查、25 项手势行为、13 组/289 份业务能力证据、15 个 XML 解析、`git diff --check` 通过。S2 精确 SHA `e01939895af10364a6287b81ee3e09482f2357a4` 的 CI `47819067349` 全部适用 job 成功。
- 真机页面与动作行为尚未执行（NOT_RUN）。S2 已提交、推送且完成 CI，进入 S3。

### S3 实际施工检查点（本地完整门禁通过，等待精确 SHA CI）

- 公共页面观察协调器、启动就绪协调器、恢复验证 gate/wiring、Android 恢复执行 gate 已归入 `shared/read` 与 `shared/recovery`；招呼页面 arrival watcher/recognizer 与招呼检查点/路由恢复适配器归入招呼 observation/recovery，私聊检查点/路由恢复适配器归入私聊 recovery。Runtime 直连实际 owner，迁移后的旧包位置不保留实现或兼容 forwarding properties。
- 唯一 `TaskExecutionController` delegate 由 `shared/task/AiReplyTaskLeaseOwner` 持有，并通过原七方法窄端口提供给两个任务 controller 与 Runtime；`integration/paired/AiReplyTaskOwnership` 仅持有配额、唤醒、交接回执、暂停的私聊恢复快照及配对瞬态状态。无 greeting workflow 时 quota 不会令私聊停止（仍以现有 workflow capability gate 控制交接）。
- 招呼 watcher 从共享页面观察协调器中完全移除：共享 coordinator 不保留招呼回调、计时参数、watcher state 或转发方法；Runtime 仍通过现有共享只读观察调度器提供 watcher 的 350ms 稳定重试、8 次上限及原随机 fallback 区间。旧两采样验证、服务/代次失效、receipt 计数与 `sessionTransitionTask` 单槽顺序不变。
- 私聊与招呼的恢复 pending/checkpoint/source state 由各自 verifier 持有；route sample state 留在唯一共享 `PageRecoveryVerificationGate`；最后 readiness wait 属于共享观察 owner。运行时直接访问 verifier，不再通过旧字段 alias 保留第二个表面所有者。
- 本地验证：架构 unittest 316 项通过；`verify_boundaries.py --root . --show-advisories` 通过；六模块 Gradle `--rerun` 测试通过（business 1,074 tests）；手势结果 25 项、业务能力证据 13 组/289 份、Android XML 解析、`git diff --check`、`:app:assembleDebug` 及 `:ocr-plugin:assembleDebug` 全部通过。失败的反射夹具已迁移到实际 owner 后复验通过。
- 精确 SHA `46e442c61ff613e730d3370e2e07bf04d20c4923` 的 CI run `47825169303` 曾在 arch-guard 失败：通用恢复硬检测把所有 recovery 目录内业务 verifier 误判为统一状态机。已将守卫精确限定为统一状态机文件名，并新增业务 verifier 不被误分类的保护测试；317 项架构 unittest、硬边界检查及差异检查复验通过。修正提交 `42ef2c2296831eccfa2cff9522106eedad001d82` 对应 CI `47825843820` 全部适用 job 成功。
- 真机恢复、观察及配对交接未执行（NOT_RUN）。

### S4/S5 实际施工检查点（S4 CI 通过；S5 删除模拟阻断）

- 30 个冻结专属目标已迁入招呼专属物理目录；原路径实现已随同批接线退出。`BIR-PROD-130` 仅移动其专属测试策略和原八项测试，不增加生产调用。`BIR-01-R2-07-EXCLUSIVE-TARGETS.tsv` 与 `BIR-01-LEGACY-RETIREMENT.tsv` 已登记本批实际状态。
- 原 `MomoSocialAdapter` 中的招呼生产流程和专属瞬态状态已迁至唯一 `MomoReceivedGreetingsWorkflow`；Adapter 只保留现有平台组合及明确接缝。招呼专属页面合同分为 `ReceivedGreetingsPagePort`，Runtime/Root 与平台入口切换至该合同；私聊及共享页面继续使用原 `ChatPagePort`。profile identity capture 的招呼实例移至 Workflow，与共享身份事务仍使用同一 `inboxIdentityCaptureLock`，run reset 顺序保留。
- 共享草稿协调器现只接收中性 `ReplySourceEvidence` 哈希；招呼输入在 Root 的原绑定确认边界转换，哈希原 UTF-8 输入及历史持久字段不变。共享 profile、metadata、mapper 未保留招呼类导入或具体写入实现。
- 收到招呼样本记录器和 JSON mapper 已迁入 `app/.../receivedgreetings/sample/`。Recorder 通过唯一 `MomoChatSessionSampleStore` 的同步 `withActiveRun` 读取当前 run scope、计数及失败回调；共享 store 保留同一 monitor、run directory、归档/ZIP 顺序和历史 manifest/privacy 字段。签名、100 样本上限、`fd.sync()`、原文件长度回滚及 keys 未变；未注册 recorder 时投影计数为 0、文本字段 false、文件 null。原 metadata 写入方法、mapper 方法及 SampleStore wrapper 已退役。
- `MomoSayHiAccessibilityInspector` 中共享页面指纹 fact/policy、快照/子树/实时节点投影迁入 `shared/page/MomoReceivedGreetingsSurfaceFingerprint`，其余招呼专属识别和列表/卡片行读取迁入 `receivedgreetings`。Adapter、通用 readiness、招呼 card policy、Golden fixtures 和测试均改接正确 owner；共享误写拒绝及页面算法保持原样。
- 当前批涉及的旧包生产引用、调用者、fixture、架构检测与黄金闭环测试均改接新 owner；原安全正负例、request/window/generation 签名、独立 source callback、gesture API 与闭环阈值保留。新增保护覆盖共享 owner 不持有 G source DTO、G profile capture 的唯一 owner、未注册 recorder 的历史 schema 投影及 hash 算法固定值。
- 本地验证通过：架构 unittest 319 项；`verify_boundaries.py --root . --show-advisories`；六模块 Gradle `--rerun-tasks` 全部测试；手势行为 25 项；业务证据 289 份报告/13 组；Android XML 13 个文件；`:app:assembleDebug` 与 `:ocr-plugin:assembleDebug`；暂存及工作区 `git diff --check`。本地 CI 报告真实执行，Gradle 配置阶段列出的 `SKIPPED` Kotlin plugin configuration checks 不计为测试通过。
- S4 正式提交：`fc68faaed96e75cd89a64e9b16485a360168b94e`；准确 SHA 的 Freedom CI run `47843634957` 全部适用 job 成功。CodeQL 与发布步骤条件跳过；未改 workflow 触发条件。
- S5 隔离副本以 S4 SHA 删除 `app/.../receivedgreetings/` 与 `business/.../aireply/receivedgreetings/` 目录后，`:business:compileKotlin` 失败。原始删除模拟报告 442 条来自 `AiReplyObservationRuntime.kt` 的未解析招呼引用，以及 `AiReplyPolicyRegistry.kt` 招呼策略注册；移除 registry 注册并尝试退役 36 个明确招呼专属 Runtime 成员后，仍有 381 条 Runtime 编译诊断。剩余触点涉及通用运行时中的招呼任务准入/配对调度/消息处理/恢复/生命周期等与私聊流程交错的分支。隔离补丁完整保存在 `/tmp/bir-s5-simulation.diff.patch`，编译日志在 `/tmp/s5_compile.log` 与 `/tmp/s5_compile2.log`；该 worktree 未提交、未推送，正式 PP-DEV 未删除招呼代码。
- 结论：S5 实际删除门禁未通过，不能将招呼业务、私聊及浏览独立可退役性标记为已验收。须返回 S4 对 `AiReplyObservationRuntime.kt` 的招呼接入逐符号完成迁移/退役，保留私聊及共享闭环；再重跑 S4 全套门禁和 CI 后重建隔离删除模拟。真机招呼、profile、发送和返回流程未执行（NOT_RUN）。
