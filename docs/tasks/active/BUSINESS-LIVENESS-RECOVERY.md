# BLR — 全业务执行活性与统一异常恢复闭环专项

> ACTIVE | 独立复核后重新打开 BLR-C/D/G/H；BLR-I 设备验收 BLOCKED / NOT_RUN
> BLR-A 基线：2956d3dd91337b75cee82afca53270cd9d9bc734；B/C 提交：1e4e860ed0a26857ef55df2f833340c8ebb2e830；CI 47504664741 SUCCESS
> 仓库：ttiaogou/FRDM；唯一施工分支：PP-DEV；不得修改 PP。
> 前期定向源码审计基线：f34dac3d75aa1fb69a074fd1e8c64e8d64cd1002（PSC-H）。
> 方案发布前核对 HEAD：a1fde299efbf3dfe8da1d732f7b3622078059278（fix: preserve stop revocation across failed authorization commit and process restart）。
> 2026-12-05 最终可执行检查点：BLR-G 代码提交 `6a6a5a743425624cb4d6e6078dd29c0eb645ca03`，完整 CI [47509083220](https://github.com/ttiaogou/FRDM/actions/runs/47509083220) SUCCESS；BLR-H 集中黄金闭环/恢复负向回归已通过。BLR-I 架构、可执行本地测试、Freedom APK 与 PP-DEV 完整 CI 均有结果；本环境无可用 ADB 设备通道，物理设备验收 NOT_RUN，故按第8节保留本文，专项未宣称最终结项。本文为临时施工输入与进度检查点，非新项目规范。

## 1. 执行入口与强制约束

Codex 接收本任务后，连续执行 BLR-A 至 BLR-I，无须逐阶段向用户确认；遇真正超出授权、证据冲突或必须用户处理的外部阻塞，记录并停止相关工作，继续可独立完成的授权事项。不要将普通测试失败当成需要用户确认的阻塞。不得伪报成功或承诺后台持续运行。

先确认 origin 为 ttiaogou/FRDM、当前分支 PP-DEV、远端 HEAD 与本地基线，检查 git status --porcelain；有不明修改、分支错误或分叉时不得覆盖、强推或重置。读取根 AGENTS.md、00 必读分片，按实际任务范围打开01至15相关分片（跨主题读并集；不依赖摘要）。读取 docs/audits/BUSINESS-REGRESSION-PROTECTION-POLICY.md、BUSINESS-GOLDEN-CLOSURES-20261130.md、现行 CI 和测试准入。触发 AGENTS.md 持续架构治理门槛时按 ARCHITECTURE-GOVERNANCE-POLICY.md 读取、维护既有治理四件套；没有触发则不制造治理负担。若分支新提交改变规范，遵守当前有效规范，不直接采用旧行号。

架构冻结：仅在现有权威所有者内修复，禁止新架构、新全局状态机、新协调器、平行恢复/观察/手势/导出入口；不得修改 AGENTS.md、规则分片、页面指纹结构、既有操作权及租约门禁、手势算法/坐标/轨迹/节律、正常业务流程、默认配置、输入发送规则及持久化契约。不得删除其他文件、有效测试或检查，不放宽断言，不改测试预期掩盖失败。新增生产/测试文件须遵守既有准入与独立授权；优先修改直接相关的现有文件。本任务仅授权本临时任务文档完工后删除，不构成其他文件删除授权。

项目目标：覆盖所有实际生产业务及子业务中已确认的四类同源缺陷；不是为每个业务另建机制，也不是无边界全仓重构。正常任务切换不等于异常恢复；旧业务恢复不得阻塞合法新业务。未知结果不得盲目重发、重放手势、重复计数或猜测成功。禁止将页面 READY 等同于业务完成或写权。保持最新停止撤权、代次隔离、安全否决和所有已验收业务契约。

## 2. 缺陷事实与证据边界

以下为 Chat 已形成的审计成果与施工裁决，Codex 应直接继承；BLR-A 仅复核相关源码差异、补齐尚未覆盖的调用链及条件性风险。已确认且相关实现未变化的根因与职责裁决不重复分析。原始设备包与 APK 构建 SHA 未确认，不能把源码路径证明冒充同版本真机复现。敏感原始证据不得入库，只保留匿名运行ID、序号、时间差、状态语义。

| ID | 根因/事实 | 初始裁决 |
|---|---|---|
| DB-01 | 动态列表 WAIT_FOR_SAFE_CARD 与 WAIT_FOR_CARD_OPEN 共用 openVisibleFeedCard；重新选中安全卡后未转换至动作准入阶段，导致派发门禁自相冲突 | 前期源码已确认 |
| DB-02 | 第二次延期回调清请求及在途标记后因阶段不符提前退出，未清旧证据或安排重扫；实际派发证据登记也要求 WAIT_FOR_CARD_OPEN | 前期源码已确认，与DB-01同批修复 |
| DB-03 | 动态长退避后返回目标语义页面，事件仅保留既有计划；首个有效恢复样本后仍可能等旧30秒定时器；普通观察集合不含部分等待阶段 | 前期源码确认恢复唤醒缺口；完整上游通知路径需复核 |
| DB-04 | 动态 obtainTargetPageOrPause 在窗口不可用时只安排固定 PAGE_STATE_POLL_MS，持续不可用未在该分支交统一恢复 | 前期确认局部缺口；其他入口是否已补救需复核 |
| XR-01 | 私聊详情搜索手势终态内部再次 scheduler.schedule，拒绝可能遗留请求占用；回调清槽后写权暂失直接退出 | 条件性缺口，须证明活性责任实际丢失才修复 |
| XR-02 | 私聊/招呼共享 READY 通知保留既有显式观察；受保护复查及普通事件行为不同，招呼入口已有专用快速唤醒 | 条件性迟滞风险，不能取消全部定时器 |
| XR-03 | 私聊图片/拦截后续子事务 ACTIVE、触摸、观察异常等外层固定500ms轮询；部分未确认返回、持久化失败使用固定恢复档位 | 确认固定频率路径，验证持续异常及合法快速确认边界 |
| XR-04 | 招呼资料卡/身份导航/行点击/返回、私聊其他导航/发送/OCR/AI、动态其他手势阶段及服务生命周期未逐调用点穷尽 | 待审计，不预设缺陷 |

设备证据摘要：
- 1796458069881-13ea0dce：第一轮选卡延期后重新调度；第二次在 WAIT_FOR_SAFE_CARD 提交，派发前拒绝并返回 DEFERRED，随后约106秒无业务推进，之后用户才手动操作。首轮有事故截图，第二轮实际停滞未独立保留现场。
- 1796458584581-ff813e19：手动离开动态列表后长期退避，首次返回至自动滑动约55秒，最后确实完成一轮浏览并返回；属于恢复迟滞，不能称永久停止。
- 1796457812669-abc71db9：息屏包封存约9秒，目标窗口/根节点不可用后仍有重检，随后主动停止。没有完整解锁失败链，不能宣称已确定解锁根因。
- 另一次约248秒窗口不可用及异常进程退出：不能推断高频重检导致进程退出。原始 ZIP 在执行环境缺失时记录 DEVICE_EVIDENCE_UNAVAILABLE，不捏造证据；不阻塞源码核查及夹具验证。

源码定位（以前期符号及行号为导航，实际执行以当前 HEAD 为准）：
- app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt：openVisibleFeedCard（约2325—2442）、obtainTargetPageOrPause（1842—1865）、observeAccountBrowseRecoveryReadOnly（459—535）、PAGE_OBSERVATION_PHASES（3224—3232）、handleManualInteractionFallback（3052—3113）。
- business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseRuntime.kt：recordCardEntryDispatch（531—535）、transitionTo、两选卡阶段（706—707）、requestRecovery（743—789）；同目录 DynamicPageRecovery、AccountBrowseScheduler。
- business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt：runFullInspection（1286—1408）、requestPageRouteObservation（5074—5127）、schedule(event)（5447—5559）、runPrivateFollowUpObservation（6058—6129）、trySearchUnreadPrivateDetail（6435—6480）、handleSessionTapResult（9421—9470）、scrollSessionList（10330—10374）、scheduleReceivedGreetingsRecoveryRetry（10567—10582）；同目录 MomoPageObservationCoordinator、PrivateMessagesTraversalTaskExecutor、ReceivedGreetingsTaskController/FlowController、ChatMessageReadCoordinator、ai/AiReplyDraftCoordinator。
- app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt：招呼入口约1931—1985、资料卡2046—2103、用户行3074—3169、列表滑动5501—5564、身份采集及各发送调用；MomoPrivateFollowUpController、MomoImageSendTransactionController、MomoInterceptionTransactionController、MomoDraftInputController。
- 共享：RecoveryScheduler、UnifiedRecoveryTransactionManager、RecoveryEventDispatcher、RecoveryCheckpointVerificationCoordinator、PageObservationCoordinator、RunSessionCoordinator、TaskCoordinator、UiWriteAuthorization、GestureExecutionCoordinator、GestureTerminalReceipt、AndroidGestureDispatcher、Service/Gateway/事件统一入口。

## 3. 共性运行契约及职责裁决

有效且未完成的任务必须拥有明确的后续责任：正常执行、在途事务及终态责任、真实已接受的调度、受控只读恢复、具备唤醒/超时/取消责任的外部依赖等待、合法交接或确认结束。不能以运行标志、日志或非空句柄代替事实；不得另造权威状态机。

- 业务状态所有者负责阶段转换、事务目标、收据、业务续接及完成确认。平台适配器负责现有执行桥与证据，不拥有跨业务决策。
- 现有手势执行器负责唯一派发通道、结果事实和串行槽释放；业务终态消费者负责所属动作清理和下一步。以 command/run/epoch/lease/visit 等既有身份隔离旧结果；保留旧回调提前退出保护，不能简单删除所有 return。
- 现有页面观察协调器负责合并与新鲜采样，RunSessionCoordinator 负责路由及 READY 通知，TaskCoordinator 与 UiWriteAuthorization 负责授权；只读通知不授写权。
- 现有恢复事务及 RecoveryScheduler 负责恢复归属、退避及唤醒；业务负责消费恢复结果。依第02分片：500ms→1s→2s→5s→10s→30s封顶；新鲜指纹匹配且身份有效后立即取消对应旧退避、复位、继续原验证；事件本身不是页面证明、不是触摸结束、不是写入许可。
- 观测系统只报告、冻结证据、关联恢复结果，不负责业务状态转换或重新派发。

## 4. 阶段施工（按序连续执行）

### BLR-A 既有审计成果接收、基线复核与剩余缺口补充审计

本阶段不是重新执行 Chat 已完成的专项审计，而是接收既有成果，快速确定当前生产基线仍适用，补齐真实未覆盖范围，形成一次完整且可追溯的施工清单。不得从头重新分析设备日志、重新定位已经确认的根因或重复讨论第3节职责裁决。AGENTS.md 的全业务审计要求由前期成果与本阶段增量审计共同满足。

**A1 — 接收成果与差异复核。** 以第2节源码锚点和下表为直接输入，将前期审计基线 f34dac3d75aa1fb69a074fd1e8c64e8d64cd1002 与当前 HEAD 比较，使用 git diff --name-status、相关路径 diff 和必要调用链核对。只复核影响既有结论的实现、调用者、授权、调度和规则差异；无相关变化的已审计路径直接继承，不重新逐行阅读或推导。最新停止撤权相关改动纳入回归保护。若既有缺陷已修复，按实际行为和证据标 ALREADY_FIXED，不重复施工；发现证据冲突时仅重新核查受影响结论。

**A2 — 既有审计成果映射（不重复审计）。**

| 已审计路径 | 既有裁决及 Codex 动作 |
|---|---|
| 动态选卡 openVisibleFeedCard、两选卡阶段、recordCardEntryDispatch、实际派发与延期回调 | DB-01/02 已确认；无相关差异直接进入 B/C 原子修复 |
| 动态恢复观察、requestRecovery、普通页面事件唤醒集合、RecoveryScheduler 长退避 | DB-03 已确认局部缺口；只补查统一路由通知、其他恢复入口及有效首样本后的快速续接，不重做已定位根因 |
| 动态 obtainTargetPageOrPause 窗口不可用分支 | DB-04 已确认局部缺口；只核对其他入口是否承担持续异常恢复，避免重复恢复 |
| 私聊 handleSessionTapResult 及 scrollSessionList 的同步/异步延期分支 | 已检查的延期路径未发现 DB-01/02 同样冲突；保留现有清理、状态回退与新鲜快照调度，不因形式相似修改；未检查的终态、调用者仍纳入补查 |
| 招呼入口 reserveEntryTap/finishEntryTap、资料卡列表入口、用户行 DEFERRED、列表自主滑动 | 已检查的请求标识、终态/延期清理路径未发现动态选卡同样阶段冲突；继承局部结论，保持现行恢复；未检查的终态/导航/调度边界补查 |
| 私聊 trySearchUnreadPrivateDetail、共享 requestPageRouteObservation、runPrivateFollowUpObservation | XR-01/02/03 已有具体源码定位；仅验证可达性、独立续接责任、正常快速核验与持续异常边界，确认才施工 |
| AI runFullInspection 空快照恢复、MomoPageObservationCoordinator、招呼恢复重试及入口 READY 唤醒 | 已阅读定向分支，存在恢复和退避机制；不重建，补齐受保护等待、事件与定时器竞争及生命周期接线的未核查部分 |

**A3 — 仅补充缺口。** 使用 git ls-files 枚举实际生产模块/入口，以现行职责及业务能力台账为导航，不依赖默认分支搜索或旧文件数；将已覆盖路径与未覆盖路径区分登记。只对未覆盖、变化影响结论、或 XR 条件风险尚未闭合的调用点开展四类缺陷审计。补查范围包括：
- 私聊：历史任务/身份头像/详情搜索剩余边界、消息读取与 OCR/模型异步、分段草稿、发送确认与计数、图片/拦截子事务、返回及任务交接。
- 招呼：资料卡、入口及用户行未核查终态、身份导航、列表快照、读取、回复/发送确认、返回及交还私聊。
- 浏览：刷新、列表/备用滑动、详情、图片/视频、位置页面、返回及其他未核查阶段。
- 共享：启动停止、锁屏/解锁、前后台及服务重连、路由通知、任务租约、手势/非手势异步终态、调度器拒绝/取消、恢复退避和故障证据接线；其他实际业务按枚举结果纳入。
仅追踪本专项四类缺陷的完整因果链：阶段→准入→同步/异步终态→清理→下一步或独立恢复责任；检查必要的 return/catch、超时、定时拒绝、代次、合法取消及交接。不得扩大为一般架构治理或重复既有正常路径验证。不同终态/独立失败边界不以已检查部分路径推定全部正常。

**A4 — 一次性裁决与开工。** 覆盖台账按业务/调用点记录 INHERITED（继承，注明原审计基线及差异复核）、RECHECKED（受变更影响复核）、SUPPLEMENTED（新增核查）；缺陷裁决 CONFIRMED / CONDITIONAL / NO_DEFECT / ALREADY_FIXED / OUT_OF_SCOPE / BLOCKED 独立记录。合并前期结论与增量结果，列出确证缺陷、受影响文件、最小修复、既有测试落点及未决项；不要求为未变的已审计路径另写长篇根因报告。确认受影响既有回归基线，不重复已经取得且仍适用的验证。

退出标准：所有实际生产业务及本专项相关子链均有继承或补充审计归属；已知根因直接进入施工，条件风险有明确裁决，未核查项及阻塞如实登记。保存最小必要覆盖清单与检查点，立即进入 B/C；不得以重新审计既有结论作为开工前置条件。相关修复仍须完成必要的代码核对与退化验证，不降低任何安全或验收标准。

### BLR-B 阶段与动作事务一致性

优先处理 DB-01/02 的同一因果链：在重新采集且确认安全卡片、有效手势命令已准备、实际提交前通过既有 Runtime 阶段转换入口进入 WAIT_FOR_CARD_OPEN；若未能生成命令保持原有安全等待。核对 onDispatched 证据、同步提交、异步结果的阶段契约；不删派发门禁、不扩大候选、不用旧坐标。确保连续延期重新扫描，成功才推进详情验证，真实派发事实才登记证据。与 BLR-C 对 DB-02 的处理构成同一个可验证原子批次，不提交仅解除门禁的中间状态。按 A 裁决修复其他业务确证的同类冲突，正确实现不动。

验收：正常选卡、无安全卡等待、重新选卡、连续两次异步延期、同步延期均有合法阶段与下一步；未经确认、窗口变化、旧代次或无租约仍拒绝；详情与返回确认不退化。

### BLR-C 终态消费与异步续接

覆盖手势、导航/BACK、头像身份、OCR、模型、草稿、发送、子事务和检查点回调的已确认缺口。核对同步/异步竞态、重复交付、调度器拒绝、取消/超时、租约丢失、页面变化、回调异常及 stop。由原权威所有者精确清理本请求的 in-flight、句柄、证据和资源；已取消或失效事务只释放自身责任，不得修改新事务。对仍有效的暂态失败安排新鲜观察或明确移交既有恢复；未知派发/发送必须核验，不能按未执行重放。XR-01 若证实，补足终态内延迟安排失败时的清理/续接，区分旧事务退出与当前事务失去写权。不可为了活性删除安全检查。

验收：每种已修复终态恰好处理一次；没有无主在途、已清槽却无下一步、重复收据、错误计数或旧回调串线。调度拒绝不得伪装已排队；真正不可调度时保留可恢复责任并记录现有生命周期接管路径。

### BLR-D 统一恢复事件唤醒和退避复位

沿事件统一入口→观察协调器→页面归属/READY→恢复事务→当前业务复核，区分同Activity标签变更、外部窗口回来及实际触摸结束。继承 DB-03 已确认的局部缺口，按 A 的差异复核及 XR-02、招呼补查裁决施工，不重新审计已核销调用点。优先修复既有公共恢复调度/事务接口，由各业务复用，禁止每个阶段堆叠特例。合格事件仅请求新鲜只读观察；有效页面匹配、当前事务/代次/租约条件成立后立即取消对应退避并复位，完成剩余现有稳定样本与检查点验证；无效样本不授权，不无限重置退避。保留正常详情停留、节律、发送未决结果与关键复查的必要保护，不能用无差别取消定时器代替裁决。去重事件风暴；并发唤醒与定时触发不得双推进。

验收：各业务达到30秒档后，合法返回触发新鲜读取并按原快速复核续接，不必等待旧30秒周期；缺事件仍靠封顶退避；错误页面/触摸中/旧代次/未知发送不获得写权，合法切换不被旧事务阻塞。使用虚拟时间确定性证明，不依赖真实等待。

### BLR-E 持续异常与资源治理

对 DB-04、XR-03 及 A 中确认的同类路径，划分短暂正常加载/手势确认/局部检索与持续不可用的外层恢复。短暂局部重检沿用既有边界；超过原有局部时限或明确异常后，由原恢复所有者保留检查点、进入第02分片阶梯退避。无现有阈值时在 A 明确依据及最小实现，禁止随意修改业务参数。核对节点/截图/OCR/模型/持久化资源释放、定时句柄、队列、证据容量及进程退出；不得以固定500ms无限观察代替长期恢复，也不能让局部次数耗尽造成永久停止。正常快速确认不被误降速。

验收：长时窗口缺失、外部页面、子事务异常、重复拒绝等保持受控有界重检；返回后可安全续接；统计观察次数、并发句柄和资源高水位，不随等待时长无界积累；真实设备资源压力结论单列，不冒充夹具证明。

### BLR-F 生命周期与中断恢复

依据 A 的增量审计裁决，实施并验证熄屏/锁屏、解锁、应用离开前台、同应用切页、短时/长时停留、服务中断/断开/重连、进程异常退出及重启；不重复已覆盖的生命周期审计。区分系统权限、服务连接、初始化、持久运行意图、页面路由、任务租约、业务阶段和手势状态。复用现有服务入口和第02分片十步恢复：保留可恢复元数据，旧节点/窗口/手势及代次失效，获取新证据，按实际页面与检查点续接。重点保护最新停止撤权持久化修复；主动停止、授权撤销不得自动写操作或自行重新授权。平台不能运行时不得承诺继续执行；条件恢复后在既有生命周期内自动重检，不要求人工点继续。未证明熄屏最终根因不得写成已证实事故。

验收：三主业务及相关子事务覆盖中断前、在途动作、未决发送、恢复中的再次离开、恢复后继续、用户停止及进程重启反例；租约与代次隔离不退化。真实设备验证另列 BLR-I。

### BLR-G 活性诊断与统一故障证据

复用现有统一观测、异常签名、Incident、双层缓冲和唯一导出入口。对已确认的无主等待、调度拒绝、持续异常及恢复迟滞记录真实阶段、事务/动作/代次、当前合法等待责任、调度事实、退避档位、触发原因与实际续接结果。已有观测能覆盖则不另建；不能仅凭固定超时、无日志或重复页面认定故障，正常停留/合法外部等待不误报。涉及页面的真实故障在发生点保存关联截图/节点树/上下文，失败明确缺失原因。合法锁屏、系统拒绝截图不得伪造；隐私脱敏、容量和 PSC 现行保留规则不变。观测不得控制业务，也不新建全局轮询 watchdog；如现有事件无法观测真正停滞且需架构变更，标记冲突并报告。

验收：第二次延期导致的真实停滞、调度失败及持续异常有可定位因果证据；正常恢复/交接无误报，既有唯一导出包含有效现场或明确缺失原因，容量有界。

### BLR-H 三主黄金闭环回归与集中退化注入

优先复用现行 BrowseGoldenClosureTest、PrivateMessagesGoldenClosureTest、ReceivedGreetings 主黄金入口及 B04/B05/B06/B07 和 A 类现有职责文件（A 阶段核对实际文件名）。共享恢复组件验证一次并验证各真实消费者接线；不要为同一问题创建多份平行测试。每个确证根因具有修复前失败、修复后通过的因果断言；在隔离夹具/工作树证明退化，不提交故障代码，不为测试移动生产状态所有权。修复阶段同步补足必要测试，本阶段汇总和补独立失败边界，不重复执行已取得等效证据的昂贵测试。

最小独立注入矩阵：
1. 浏览连续两次派发前延期→新鲜重新选卡→详情/图片验证→Back确认列表→继续；无安全卡、过期目标、取消反例。
2. 私聊动作/详情搜索异步结果或调度拒绝→可控恢复→读/回复/确认/计数/返回/下一用户；无未知发送重放、无重复计数。
3. 招呼入口/用户行/滚动延期→安全续接→回复确认计数→返回交还私聊；不因恢复误切任务。
4. 三业务长退避后同页/跨页返回；有效事件唤醒、无事件兜底、无效事件风暴、旧timer、旧代次、用户仍触摸反例。
5. 持续窗口不可用/子业务异常及服务重连/重启；有界观察、资源回收、最新主动停止撤权保护。
6. 取证和导出：真实失败点关联、缺失原因、恢复后业务确实续接、无敏感数据泄露及正常证据容量退化。
每项标记生产组件/组合/真机证据等级与实际测试方法；单元不冒充完整业务。若原有黄金入口已有等效断言，复用并记录映射，无需复制。

### BLR-I 最终验证与交付

使用实际 CI 工作流和仓库既有命令；至少核验 python3 -m unittest discover -s tools/architecture -p 'test_*.py' -v、python3 tools/architecture/verify_boundaries.py --root .，及现有 Gradle 全量测试、适用 APK 构建、安全检查、业务证据门禁。基线测试失败区分既有失败和本次退化；不得改断言或跳过检测。每阶段仅执行相关快速验证，最终集中全量验证；CI 按实际触发分支/事件判断，未触发不算通过。核对最终 HEAD、文件清单、diff、编码、实际读取目标分支内容与 CI 对应 SHA。

真机验收：三主业务正常闭环；动态连续延期恢复；三业务短/长页面切换、离开前台及重新进入；熄屏解锁、服务重连/进程重启；必要的长时资源/现场截图节点树导出；用户停止不恢复。记录 APK SHA/版本、设备、运行ID、结果；无设备标 NOT_RUN，无法获取完整故障记录标 PENDING，禁止冒充完成。按现行规范，必要真机验收及必需门禁未满足不得正式 APK 交付。

退出标准：所有确认缺陷修复并证据验证，条件风险已明确裁决，独立未决风险有归属；无未授权修改，所有必需验证通过，必要真机验收完成，报告真实可复核。若无法完成，保留本文，不标全专项完成。

## 5. 持续施工与中断恢复协议

- 在每阶段开始时写入当前 HEAD、范围、状态 IN_PROGRESS；阶段完成时记录实际修复/证据/测试结果/下一步。检查点不是口头聊天；以本文件受控修改或现行治理台账持久化，避免每个文件一个提交。每个独立安全闭环形成原子提交（DB-01/02同批）；同一阶段不因文件数拆散。未经验证的局部修改不得宣称完成。
- 每阶段完成即继续下一阶段，不输出等待确认的交付问句；只有用户停止、明确安全/授权冲突、无法解决的环境阻塞才暂停受影响工作。阶段状态 PENDING / IN_PROGRESS / VERIFIED / BLOCKED；设备另用 NOT_RUN。静态审计完成不等于验证通过。
- 中断恢复：重新读 AGENTS.md 和本文，检查远端/本地 HEAD、工作区、已有提交和检查点。对比已完成阶段基线与当前 diff；未改变的已验证结论直接复用，改变相关代码时仅复核受影响范围。先处理上次未完成事务/测试，再从最早未核销阶段继续；不得重复全仓审计、重复施工、覆盖用户修改或重复跑无关全量 CI。
- 可因依赖关系合并相邻阶段的原子提交，但检查点须独立可追溯；禁止在业务不完整状态提交只修一半的代码。提交后从 PP-DEV 实际读取全部变更文件并核对 SHA/差异。若只具备本地环境，不伪报已推送；记录准确续接所需 commit/diff 与未推送原因。
- 不新增永久施工管理体系。本文中的阶段、ID、检查点是本次任务记录，不是生产运行状态或项目规则。

## 6. 施工检查点（执行者原地更新）

| 阶段 | 状态 | 实际证据 / commit / 验证 / 下一步 |
|---|---|---|
| BLR-A | VERIFIED | HEAD 2956d3dd91337b75cee82afca53270cd9d9bc734；前期基线 f34dac3d75aa1fb69a074fd1e8c64e8d64cd1002 至当前，仅 MonitorStore 停止撤权生产修复影响生命周期保护；其余 BLR 源码锚点未变，继承此前审计。基线完整 CI 47503287093 SUCCESS（架构、全模块测试/业务证据、两 APK；CodeQL/发布按 PP-DEV workflow 条件 SKIPPED）。剩余调用链补审与裁决见本节覆盖台账。
| BLR-B | VERIFIED | DB-01/02：新鲜安全候选及可执行统一手势命令准备后，经 Runtime 转入 WAIT_FOR_CARD_OPEN；派发前延期清证据并重扫。与 C 原子提交 1e4e860ed0a26857ef55df2f833340c8ebb2e830；架构、全部模块测试/业务证据、两 APK CI 47504664741 SUCCESS。 |
| BLR-C | VERIFIED | XR-01：详情搜索终态调度拒绝时只释放本请求、已实际派发结果不重放、显式未派发 DEFERRED 可恢复尝试，并请求既有统一只读检查点恢复；同一原子提交 1e4e860ed0a26857ef55df2f833340c8ebb2e830；CI 47504664741 SUCCESS。 |
| BLR-D | VERIFIED | DB-03 CONFIRMED；当前事务的有效新鲜页面样本可将长退避复位到既有快速只读复核，错代与触摸不唤醒。提交 eb358c0c4a91e78c746131f37c8cbcf29d8bb1b6；本地 305 项架构测试、verify_boundaries、diff check 通过；CI 47505553234 SUCCESS（架构、全模块测试及业务证据、Freedom 与 OCR plugin APK；CodeQL/发布按 PP-DEV 条件 SKIPPED）。 |
| BLR-E | VERIFIED | DB-04：窗口不可用改由既有 pauseAccountBrowse 保存检查点并进入统一只读恢复。XR-03：同一 child 的连续 observe 异常使用现有 500ms、1s、2s、5s、10s、30s 退避，成功样本清零；健康 ACTIVE 仍为 500ms。提交 3754b50a38d116d0723413b4325d5c2208aaacc3；307 项本地架构测试、verify_boundaries、:business:test、:app:testDebugUnitTest 均通过；CI 47506899471 SUCCESS（全模块测试与业务门禁、架构、两 APK；条件性 CodeQL/发布 SKIPPED）。 |
| BLR-F | VERIFIED | 未发现新增可证实生命周期缺陷，生产代码 NO_CHANGE。现有 RunSessionLifecycleProtectionTest 对应类、AndroidServiceLifecycleProtectionTest 对应恢复/活动证据类共 94 项通过；BusinessRecoveryAdmission/RecoveryCoordinator/Scheduler/Transaction 定向测试 46 项通过；Browse/Private/Greetings 黄金入口 82 项通过。复核 `onServiceConnected` 先订阅后恢复、fresh Activity probe、READY/精确租约接力、disconnect/destroy 先代次撤权再清理、stop marker failed-commit 反例。F 文档记录提交 `8d510f6d23b37db75302884c2ecea34ea6699c07`，CI [47507804965](https://github.com/ttiaogou/FRDM/actions/runs/47507804965) SUCCESS；物理熄屏/解锁及重启设备场景 NOT_RUN，解锁事故根因仍未证实；“偏好与撤权 marker 同时不可写后重启”保留既有风险边界，不宣称解决。 |
| BLR-G | VERIFIED | XR-03 在既有 `RunDiagnosticInput`/`newObservationTrace` 与 `RunDiagnosticsManager` 入口记录子事务哈希、task/run generation、action、退避次数/时长及真实调度结果；定时重排拒绝时请求既有 coalesced full-observation 只读回看，并分别记录回看接受/拒绝，不重放子事务动作。`AiReplyObservationRuntimeTest` 两项 XR-03 定向测试 PASS（连续 500ms、1s、2s、5s、10s、30s、30s 退避；调度拒绝→事件回看已接受、检查点保留、无重复草稿/动作）；最终 307 项架构单测与 `verify_boundaries.py` PASS。提交 `6a6a5a743425624cb4d6e6078dd29c0eb645ca03`；CI [47509083220](https://github.com/ttiaogou/FRDM/actions/runs/47509083220) SUCCESS：架构、全部模块/业务证据门禁与两 APK 成功，条件性 CodeQL/发布 SKIPPED。设备故障现场附件仍待真机确认。 |
| BLR-H | VERIFIED | 三主黄金入口 Browse/Private/Greetings 分别 25/48/9 项 PASS；现有恢复 trace、checkpoint verification、scheduler、transaction state/manager 42 项 PASS。复用生命周期阶段的 94 项 service/run/stop/restart 测试和 46 项恢复入口测试，不重复施工。调度拒绝的隔离负向注入见 G 新增 `l07bRejectedFollowUpRetryScheduleIsDiagnosedAndRetainsCheckpoint`；无重复文本草稿/业务动作且原检查点保留。H 未改生产代码及安全断言。 |
| BLR-I | BLOCKED_DEVICE | 本地 307 项架构单测、`verify_boundaries.py` PASS；`business/core/gesture-core/gesture-runtime/app` 测试任务 PASS；Freedom debug APK `:app:assembleDebug` PASS。`:ocr-plugin:testDebugUnitTest` 与本地 OCR 插件 APK 被 `prepareBundledOcrModels` 外部下载阻塞（`UnknownHostException: huggingface.co`），因此本地 `verify_business_results.py` 报 OCR 两套必需测试未运行，不记 PASS。PP-DEV CI [47509083220](https://github.com/ttiaogou/FRDM/actions/runs/47509083220) 已验证全部测试/业务门禁、架构门禁及 Freedom/OCR plugin 两 APK SUCCESS。`adb devices -l` 无法启动服务（受限环境的 `/home/agent/.android` 只读），无设备可用；三主业务实机闭环、切页/熄屏解锁/进程重启和真机诊断附件解包核对均 NOT_RUN。保留本文件且不宣称专项最终验收或删除临时方案。 |

### BLR-A 覆盖台账与裁决（基线 2956d3dd91337b75cee82afca53270cd9d9bc734）

| ID/路径 | 覆盖来源 | 触发→终态/后续所有者 | 裁决、修复与验证映射 |
|---|---|---|---|
| DB-01/02 动态安全卡重选、`openVisibleFeedCard`、派发证据 | INHERITED f34dac3；相关实现差异复核未变 | WAIT_FOR_SAFE_CARD → 新鲜候选/安全坐标命令 → 统一手势；Runtime 阶段门禁与 `recordCardEntryDispatch` 要求 WAIT_FOR_CARD_OPEN。重选路径缺阶段迁移使准入自相冲突；第二次延期无法重新到真实派发点 | CONFIRMED；B/C 同批，在有效手势命令准备后、统一手势提交前调用现有 Runtime 阶段迁移；延期回退继续清旧证据并重新扫描。测试落点 BrowseGoldenClosureTest 与现有 A05 架构检测 |
| DB-03 动态恢复事件/长退避 | INHERITED 根因 + SUPPLEMENTED RecoveryScheduler、PageObservationCoordinator、RunSessionCoordinator 与 AccountBrowse route 接线 | 当前 Activity READY 精确租约回调触发新鲜只读读取；同事务 `RecoveryScheduler.begin()` 保留已挂定时器/backoff，首个稳定样本无法重排 30s timer | CONFIRMED；D 复用现有 scheduler，在业务已验证的恢复观察样本后重置并安排现有快速稳定验证；错页/触摸/旧代次不触发；现有 RecoverySchedulerTest 与 BrowseGoldenClosureTest |
| DB-04 `AndroidAccountBrowseWorkflow.obtainTargetPageOrPause` | INHERITED + 调用者复核 | window unavailable 只排 300ms 普通步骤，未建统一恢复检查点；恢复/服务重连另有 owner 但该分支未进入 | CONFIRMED；E 经现有 `pauseAccountBrowse`/`AccountBrowseRuntime.requestRecovery` 保存检查点并进入只读恢复，不改局部正常轮询参数；现有浏览恢复测试及 A05 检测 |
| XR-01 私聊详情搜索 gesture terminal 调度 | INHERITED + GestureExecutionCoordinator `notify` 边界复核 | terminal 回调内 `scheduler.schedule` 可抛 RejectedExecutionException；`notify` 隔离回调异常后，active request id 与同 visit attempt 槽保留，阻止后续搜索/正常结算 | CONFIRMED；C 在现有业务 owner 精确清请求槽，保持已派发结果不重放，并移交 `recoverTransientPrivateGesture` 的统一检查点观察；已有 PrivateMessagesGoldenClosureTest / RuntimeProtectionTest，补拒绝注入 |
| XR-02 READY 与显式观察计时器竞争 | SUPPLEMENTED `requestPageRouteObservation`、受保护 send/private inspection 与 coordinator READY exact-lease | READY 仅请求新鲜读取；既有显式发送/关键滚动复查被保护，入口重试有明确针对性唤醒；普通 timer 有界且仍负责后续观察 | NO_DEFECT（无已证实丢失责任）；保留，不做无差别取消 |
| XR-03 私聊图片/拦截子事务 500ms观察 | SUPPLEMENTED `runPrivateFollowUpObservation`、`PrivateFollowUp` 与 `MomoPrivateFollowUpController` 进度契约 | `observe()` 异常原先每 500ms固定再读；ACTIVE/用户触摸也用同间隔。ACTIVE 属事务进行态，修改整体节律会影响快速平台确认 | E 将连续异常计数归当前私聊 child 事务，使用现有只读退避函数至 30s；成功观察清零，检查点与原事务保留；健康 ACTIVE 仍 500ms。用户触摸路径仍由现有触摸/事务所有者决定，未改变。行为测试与 E CI 待核。 |
| XR-04 招呼/私聊其余终态及浏览导航/滑动/媒体 | SUPPLEMENTED 按生产源码及现行闭环入口定向核对 | 入口/行手势已通过各 owner 的结果分类、事务槽、页面/租约条件决定下一步；主动切换、未知派发、未知发送走现有只读恢复/核验；浏览导航及图片/返回分阶段验证 | 对已查看调用点 NO_DEFECT/INHERITED；条件及未遍历资源生命周期不作“全仓已证”表述，具体阶段仅处理新增确证同类缺口 |
| 生命周期/服务/用户停止 | RECHECKED 2956 与 f34 基线差异；BP-007/010/011、AIOBS-002/006 保持既有治理证据 | service disconnect 使旧代次/操作权失效并保留业务检查点；用户停止进入既有显式撤权；最新 MonitorStore 停止 marker 作为负向回归保护 | NO_DEFECT 新增施工；保留 MonitorStore 语义与现有 RunSessionLifecycleProtectionTest；设备进程重启与双持久化同时失败仍为原治理待验，不在 BLR 擅改 |

覆盖台账最小行格式：ID | 主/子业务 | 路径:符号 | 阶段/身份 | 触发及终态 | 后续所有者 | 审计来源/基线（INHERITED、RECHECKED、SUPPLEMENTED） | 缺陷证据及可达性 | 裁决 | 修复commit | 测试映射/证据等级 | 未验证项。
每一未完成项必须有明确原因和下一步，不能用“整体正常”代替逐项裁决。相关长期台账使用现有落点，不制造空壳或重复文件。

### 独立复核返工检查点（基线 a39b085b7fe70b42921e2ee6fa73cc0a08b410e8）

- BLR-C：补齐私聊详情搜索 command/run/action generation/visit 终态隔离，旧请求不启动新事务恢复；当前 visit 暂时失去写权时保留已有恢复或交既有检查点恢复。既有行为测试增加定时拒绝及停止后迟到回调反例；新提交自动验证 PENDING。
- BLR-D：现有合并页面事件在恢复阶段通过 Runtime 调用已有只读观察，无须普通业务阶段白名单，保留触摸和原稳定采样门禁；新增虚拟时间行为测试覆盖第一次返回采样、无效事件、旧 timer 和第二份新鲜样本。新提交自动验证 PENDING。
- BLR-G：实际私聊 settle 拒绝使用既有统一结构化诊断入口；动态卡片当前事务终态阶段冲突或重扫调度拒绝使用同一 BROWSE_CARD_ADMISSION episode 的 CONTINUATION_FAILED，真实故障即触发、普通延期不误报，既有详情确认负责核销。新增现有诊断文件内触发窗口/节点/截图/封存导出测试。恢复和窗口不可用继续使用现有统一恢复 opening；设备现场关联、实际 ZIP 验收 NOT_RUN。
- BLR-H：新增现有 B03 Android 工作流夹具的连续两次异步延期、重新定位、详情及图片索引确认、Back与列表位置确认、下一轮滑动，以及首轮重扫调度拒绝/双样本恢复反例。C/D 生产组件测试保留。以上新提交自动验证 PENDING；不以静态源码断言替代行为证据。
- BLR-A：只补上述返工关联覆盖，不重启全仓审计。BLR-I：尚无设备验收结果；禁止提前删除本文。执行原有 CI，核对新提交及真实回归结果，按剩余缺口续接。既有表中的 VERIFIED 是返工前历史状态，相关阶段以本检查点为准。

## 7. 最终交付清单

报告仓库/PP-DEV/起始与最终HEAD、各阶段处置、实际修改/新增/删除文件（路径及原因）、已确认缺陷及同类修复矩阵、未证实问题的裁决、测试/退化注入实际结果、CI运行链接及对应SHA、构建状态、真机结果、证据缺失和风险。区分源码完成、自动验证完成、真机验收完成；不把 READY、手势完成或日志当成业务黄金闭环。保留必要永久回归映射和事故核销记录于现有合规台账；禁止入库原始敏感诊断。

## 8. 完工后删除临时施工文档（用户明确授权）

仅当 BLR-A 至 BLR-I 全部核销，必需验证及必要真机验收完成，最终报告和永久证据映射已通过现有合规落点留存，才执行删除 docs/tasks/active/BUSINESS-LIVENESS-RECOVERY.md。删除前确认文件路径、分支和最终 HEAD，不删除 docs/tasks/active 目录中的其他文件或任何其他文档。删除属于最终核销提交，可与最终合规记录同一原子提交；核对 PP-DEV 实际文件已不存在，确认最终 diff 只有预期变更，并对最终提交执行适用文档/架构/CI门禁（生产代码未变时复用相同源码已验证证据并记录对应关系）。如最终门禁失败，修复核销问题；不得隐瞒或绕过。若尚有阻塞、必需验证失败或真机 NOT_RUN，保留本文及准确检查点以便继续，不提前删除、不宣称专项完成。删除后由 Git 历史及既有正式记录追溯，不另复制临时施工文档。

