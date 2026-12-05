# AUDIT_CHECKPOINT — PP 当前治理检查点

## PDC-G 接口、兼容层与废弃资产裁决及清理

- 阶段基线：`35207585e3ab4c9f638be97ebb0e74ed1fad970f`；确认仓库 `ttiaogou/FRDM`、origin `https://github.com/ttiaogou/FRDM.git`、当前分支 `PP-DEV`、基线工作区干净。阶段范围仅 PDC-G。
- G1 / R09G-G04：基线 `ChatPagePort` 有 47 个声明、一个生产实现 `MomoSocialAdapter`。`isReceivedGreetingsListActivity` 和 `canSafelyNavigateBackToSessionList` 仅有接口/实现定义，没有生产、测试、资源、Manifest、AIDL 或反射消费者；已从现有端口和 Adapter 移除。`receivedGreetingsCurrentIdentityStatus` 仅在 Adapter 自身样本投影调用，已保留原值与可空语义并改为 Adapter 私有 helper。其余端口有生产/测试消费者或承担 fixture fallback/default capability 契约；未拆接口。`ChatMessagePort.readRecentMessagesForSendConfirmationAsync` 的三种签名保留：现有 coordinator 调用五参新鲜度合同，四参和三参仍由调用/测试替身及兼容 fallback 覆盖。
- G3 / RD-04：旧 `PluginManager` 未发现生产实例化，但旧 `IOcrPluginService` 客户端、服务端 `legacyBinder`、ACTION 分流、两 APK AIDL 和架构硬检测仍在；无外部旧/新 APK 切流或互操作证据及独立退役授权，全部 RETAIN/DEFERRED，不移除协议资产。
- G5 / R09G-G02：`GesturePolicyPort.kt` 仍为注释占位，`:core` 仍将其排除，边界检测与 gesture safety 测试仍引用；本阶段未获文件/配置退役授权，保留。未改手势代码/参数。
- G6 / R09G-G01：`MonitorOverlay.showNodeMoreMenu` 仍有现行结构与 UI 契约检查；历史移除曾导致两项菜单契约失败，保留。
- G7：`ENABLE_MICRO_PERTURBATION` 仍由 `MomoGesturePolicySettingsProvider` 消费；`MainActivity.onActivityResult` 仍为导出及图片导入回调入口。二者保留。R09G-G03 七组相同函数体维持既有 RETAINED；R09G-G05 的大文件 advisory 不按行数拆分，留待具体职责证据，不在本阶段扩展范围。
- 裁决及实际变更：R09G-G04 部分精确清理两个无消费者声明；OWN-23 更新为 ChatPagePort/MomoSocialAdapter 当前职责。无新增/删除文件、无依赖或行为流程变化。保留/延期项见上文及 R09G-G01/G02/G03/G05。
- 验证状态：本次修改后执行 `:business:test` 的招呼闭环/Runtime保护/读取协调器和 `:app:testDebugUnitTest` 的 Momo 收到招呼/身份恢复测试，BUILD SUCCESSFUL；全量架构 unittest 293/293 通过；`python3 tools/architecture/verify_boundaries.py --root . --show-advisories` 通过（16 项 advisory）。`git diff --check` 通过。双 APK 完整 CI 待提交后核验；未声称本地双 APK 构建。CI 结果未确认前不准入 PDC-H。真机 NOT_RUN。
- 提交：NONE（本记录为提交前检查点）；下一步在确认分支/基线与五个相关文件 diff 后一次提交并检查 PP-DEV CI。

## PDC-F 平台适配、浏览及 UI 事务职责归位

- 阶段基线：`e6bbe0750a6e7e1062d73c4d2406b11e5d71b0cf`；施工前确认 `origin` 为 `https://github.com/ttiaogou/FRDM.git`、当前及远端分支均为 `PP-DEV`、工作区干净；唯一范围为 PDC-F。
- F1 审计：`MomoSocialAdapter` 复用已有平台与事务组件；节点/窗口采集、操作授权复核、手势派发及回调编排保留在平台 Adapter。正常返回与恢复返回的两个 `MomoSayHiListReturnConfirmationPolicy` 实例及其使用点分别保留。发现 `sayHiDeferredSafeEvidenceOnlyWait`、`sayHiFilterSettingsUnavailableLogged`、`sayHiPendingVerifiedReturnRow` 三项 Adapter 直接读写的运行期观察/页面事务状态错误放在遍历账本类；本阶段从 `MomoSayHiTraversalState` 移回 `MomoSocialAdapter` 私有字段，不改变读写条件、默认值、清理点或返回事务顺序。身份解析、图片发送、拦截及 OCR 语义不改。
- F2 审计：`AccountBrowseRuntime` 内部唯一执行状态机 phase 转换并持久化检查点；`AndroidAccountBrowseWorkflow.phase` 是转发代理并维护动态页等待平台时间戳。图片位置通过 `SocialBrowsePort` 读取，Runtime 生成/持有翻页计划与进度，Workflow 仅执行现有手势并观察新证据。`AccountBrowseNavigationExecutor`、`ScrollExecutor`、`PopupExecutor`、`RecoveryExecutor` 保持执行器职责，未发现需迁移的业务状态。
- F3 审计：`MainActivity` 保持唯一导出入口，以及 SAF picker、URI/ContentResolver、Activity 生命周期、异步 Worker/UI 回调所有权；`SessionSampleArchiveManager` 保持 archive prepare/bundle/pending/write/readback/hash/cleanup 文件事务。现有 `test_observability.py` A09 对活动回调及回读/清理顺序实施保护；没有证据支持移动 Android URI 事务或另建导出入口。有效 `onActivityResult` 保留。
- F4 审计：`RunDiagnosticsManager` 仍为统一诊断入口；rolling、incident、history、AI export 和样本 archive 各自保留留存/冻结/历史/投影/归档职责，`AppCompositionRoot` 负责依赖组装、`RunSessionCoordinator` 负责全局页面路由。`MomoChatSampleNodeTreeStore` 写出 JSON/TEXT/XML 三种格式并由同一归档目录整体打包；未发现足以退役格式或改变同步写入方式的全量消费者及性能证据，AIOBS-001/002 及设备/长时性能事项保持原状态。
- 有限裁决：OWN-10 对三个瞬态标记 `RELOCATE` 到 Adapter，遍历账本与持久化不变；OWN-11、OWN-23、OWN-30/31/32 的现有合法边界 `RETAIN`。R10-001/002/003、AIOBS-001/002/003/004/005/006/007/008/009/010/011/012 及相关设备/容量缺口不由此阶段关闭。未新增或删除文件；涉及职责表事实更新、原有生产源与现有 A02 检测。
- 验证：`:app:testDebugUnitTest --tests com.freedom.adapters.social.momo.MomoReceivedGreetingsProtectionTest` 通过；新增 `PlatformComponentOwnershipTest.test_greeting_page_transaction_markers_stay_with_adapter` 通过；完整架构 unittest 293/293 通过；`tools/architecture/verify_boundaries.py --root . --show-advisories` 通过；`:app:assembleDebug` 本地成功。联合构建 `:app:assembleDebug :ocr-plugin:assembleDebug` 在 `:ocr-plugin:prepareBundledOcrModels` 因环境代理 HTTP 403 失败；未绕过模型校验，完整 CI 的 OCR APK job 待核验。真机、SAF 实际回读及长时性能 NOT_RUN，不能以静态职责审计替代。

## PDC-E 私聊与招呼业务职责归位

- 阶段基线：`5bfcc616dd5087c76eb62d661b47ab6b07c93140`；施工前确认 `origin` 为 `https://github.com/ttiaogou/FRDM.git`、当前及远端分支均为 `PP-DEV`、工作区干净。范围仅为 PDC-E，本阶段不授权进入 PDC-F。
- 已审计私聊读取→回复/发送确认→返回检查点→配额/交接链路，以及招呼任务入口、列表/返回确认、配额收据与交还。`AiReplyObservationRuntime` 的页面身份、新鲜快照、READY、操作租约、业务收据准入与跨任务编排属于合法职责并保留；`ReceivedGreetingsTaskController`、`ReceivedGreetingsTaskFlowController` 当前业务阶段裁决无已证明重复，不移动；`PrivateMessagesTaskController` 保留为既有租约门面；`AiReplyDraftCoordinator` 的草稿、发送确认与幂等语义不变。
- 已确认并施工两个职责越界：Runtime 原先直接写 `PrivateMessagesTraversalTaskExecutor` 的确认发送运行代次/收据/返回游标，现归为 executor 内部的单一转换；Runtime 原先直接操作 `AiReplyTaskOwnership` 的配额记录/切片、私聊交接与重定位义务、pair wake due/退避/接管状态，现通过 owner 方法执行。owner 方法仍只在原有证据和租约判断通过后由 Runtime 调用；收据身份、去重、配额限制、任务顺序、调度节奏、恢复与持久化顺序保持。
- 有限候选裁决：OWN-09 `RELOCATE`（确认发送检查点字段写入归遍历执行器）；OWN-12 `RELOCATE`（配对任务状态转换归现有 owner）；OWN-10、OWN-13、OWN-16 的合法流程/页面/业务编排、OWN-18 草稿与确认事务 `RETAIN`。L10-003 继续 `VERIFY_PENDING`，本阶段单测不能替代真实设备闭环验收。无新增恢复体系、任务中心、生产文件或测试文件。
- 本地基线阶段回归（修改前）：`PrivateMessagesTraversalTaskExecutorTest`、`PrivateMessagesGoldenClosureTest`、`ReceivedGreetingsGoldenClosureTest`、`AiReplyObservationRuntimeProtectionTest` 通过。修改后相同四组测试通过；全量 `:business:test --rerun` 同次多模块 CI 测试尝试执行。架构 unittest 292 项通过，`tools/architecture/verify_boundaries.py --root .` 通过。完整多模块测试命令因 `:ocr-plugin:prepareBundledOcrModels` 下载模型时环境代理返回 HTTP 403 失败，不能据此宣称所有模块门禁通过；远端 CI 待阶段提交后核验。设备/三闭环真机验收 NOT_RUN。
- 实际修改限于既有 `PrivateMessagesTraversalTaskExecutor.kt`、`AiReplyTaskOwnership.kt`、`AiReplyObservationRuntime.kt`、两份既有业务测试、`test_entry_authorization.py`、`test_lifecycle_recovery.py`、`verify_boundaries.py`、职责表及本检查点；无删除/新增文件。最终 diff 与提交后回读仍待核验；远端 CI/设备验收尚未完成。

## PDC-D AI 读取协调器模型失败重试生命周期

- PP-DEV 阶段基线 `d1685270c8e9e3dbdb623fc3a0a708a2bbf3d7c4`，远端 PP-DEV 同 SHA、工作区干净。`ChatMessageReadCoordinator` 现独占私聊与招呼两条模型失败重试 lane 的失败引用、定时句柄、重试代次、完成和清理；两条 lane 使用独立状态实例。Runtime 通过只读状态查询及协调器事务方法建立/调度/完成事务，保留业务资格、当前租约、运行代次、会话/页面新鲜度、空输入框、发送未知阻断和最终重试动作。招呼的 `readyToDefer`、安全 BACK 和延期规则保持原位置。
- 读取协调器调度回调在执行 Runtime 业务核验前验证 lane 代次与失败对象身份；新事务替换、访问清理及调度取消使旧回调失效。调度器抛错时先清空已取消句柄，保留失败事务，允许下一次新鲜页面观察重新排程。未迁移租约、任务所有权或全局恢复状态；未新增生产架构层。
- 本地基线相关测试（修改前）：`ChatMessageReadCoordinatorTest`、`AiReplyObservationRuntimeProtectionTest`、`PrivateMessagesGoldenClosureTest` 通过。修改后相同三组通过；完整 `:business:test --rerun` 通过。`ChatMessageReadCoordinatorTest` 增加 lane 隔离、替换后的迟到回调拒绝、私聊进入待草稿状态及调度异常后重新排程；现有招呼模型失败重试/延期/未知发送/租约撤销保护均通过。完整架构单测 292 项通过，`verify_boundaries.py --root .` 通过；完整多模块 Gradle/远端 CI 尚待阶段提交验证；真机 NOT_RUN。
- 本阶段范围为 `AiReplyObservationRuntime.kt`、`ChatMessageReadCoordinator.kt`、既有 `BusinessMessageSessionProtectionTest.kt`、既有 `test_responsibility_ownership.py` 及 OWN-14 职责表；无新增/删除文件。阶段提交及其 PP-DEV CI 待提交后回读。

## PDC-C AI HTTP 公共机制收敛

- PP-DEV 基线 `19f69b0ae16f31d41cd1e8a463f9cc443fe0269e`。OWN-17 两个 Transport 复用现有 `AiHttpTransportSupport` 的连接配置、提交、限长读取、诊断阶段、异常映射及释放。OpenAI 兼容 JSON 在连接前构建，DeepSeek JSON 在配置连接后构建；服务商选择、解析、请求 ID 和诊断脱敏保持原契约。
- 原测试保留，针对编码失败边界、超时、响应超限、解析失败与断开补回归。R09G-G03 其他相似组沿用保留裁决。真机未运行，完整验证以本阶段 CI 终态为准。

## PDC-B 私有代码清理

- PP-DEV 执行基线 `65cb52314e16be3909f38209085600475b174c7f`。RD-01 清理无调用的 Gateway 私有 `safeBoolean`，保留其他节点读取与回收方法。RD-02 清理无调用的 Activity 日志格式化委托，保留现有格式化器和导出链路。A09 改用相邻的活动结果回调作为检查范围终点，保留写入、回读、清理与重试槽释放的原顺序断言。
- R09G-G01 悬浮菜单沿用保留裁决。PDC-A 有限清单无其他 B 阶段候选。真机未运行，远端验证以本阶段提交对应的 CI 为准。
- 本地 291 项架构测试与架构硬检测通过。比对确认迁移前后的导出检查范围相同。隔离验证将回读移至相邻回调，原 A09 顺序断言拦截；恢复后正例通过。

## 最近工程验证基线

- 仓库 `ttiaogou/FRDM`；唯一授权分支 `PP-DEV`。最近已通过工程验证 SHA `fd799408d77cd78c9b26ea9a896f2a35b405a004` [CI 47392452242](https://github.com/ttiaogou/FRDM/actions/runs/47392452242) SUCCESS（第二批）；真机 NOT_RUN。

- 第二批 CAP-A–D：原诊断 writer 增加 resource_usage.json 分项逻辑字节、文件数、已知缓冲、5m/1h/5h/24h 检查点及封存峰值计量，纳入原清单/导出；未测堆、队列载荷等不置零。原诊断及独立故障保留按价值优先级、活动保护及有界淘汰汇总执行；临时归档/导出预检物理空间，清理可识别废弃副本而不删原证据。既有分项预算不变；真实长期样本尚缺，CAP-B 全局数值及统一总量写入准入未定标，会话图片/索引及完整堆占用仍无全局上限；CAP-C/D 部分施工，设备 NOT_RUN，第二批 CI SUCCESS。

- 第三批 CAP-E/ER8：继承第二批 fd799408 / CI 47392452242 SUCCESS（架构、业务与双 APK 构建；CodeQL/发布跳过），既有 B05 两主任务各100轮、100次重复故障、事务隔离、首次恢复保护、轮转与历史淘汰、进程恢复、导出回读证据不重复建设。集中补可用空间为零时拒绝封存、原分段不丢失及恢复后封存；可选目录扫描遇写入器压力或原2秒计数周期时间片主动停止并明确 PARTIAL；资源检查点跨 run、损坏、部分/异常恢复状态与统一导出哈希完整性纳入原 B05。CI PENDING。真机 5m/1h/5h/24h NOT_RUN，CAP-B 数值、总量准入、未限定样本/堆及全局压力验收仍 OPEN，不得核销 AIOBS-007 或宣称最终验收完成。

## 当前治理任务

- 证据留存阶段四 ER4-A/B：基线 `a8e59f05ed4bb90782768af2ac513574d699b29b`，CI 47355169306 FAILURE（架构 290 项中 A02 1 项失败，动作安全及业务闭环通过，APK 跳过）；本次仅将 A02 活调用保护迁移至带来源的 Gateway 调用及默认注入工厂，在原负向用例独立验证断开两处边界，生产代码不变；修复 CI 47359120219 SUCCESS。现有 RunBusinessCycleEvidence 记录权威起始 eventId，RunDiagnosticsManager/Port 捕获不可变来源并复用 v2 parentEventId，保留旧父链及原事务 trace/request/action、局部代次；生产者在原观察、OCR 读取、模型发起/重试/发送、浏览动作、手势命令处传递来源，不靠日志时间推断；跨 run 拒绝、缺失身份不借用当前闭环。B05 原文件新增迟到/跨代/跨任务/跨 run、codec 与原身份回归；A07 原网关断言迁移为带来源调用并保护旧注入工厂。原 rolling store、容量、故障分类、业务决策、恢复、手势及统一导出策略不改。限制：起点入队不等于落盘，ER4-D 必须核验原始起点实际存在；尚未穷尽所有普通/异步生产者（包括 OCR 逐行/全局 relay、历史恢复及部分 legacy），不得据此主动淘汰未关联记录。ER4-C 本批：OCR 逐行、递归裁剪、隔离识别沿用原批次日志 sink；原 writer 按实际写入起点、直接父链、run/主任务、序列及 loss epoch 区分候选、未证实和保护记录，B05 增加入队未写、旧闭环、跨任务/run、故障和原槽不变的回归。第一批 CI 47364182805 SUCCESS。ER4-C 剩余处置：原 OCR relay 用有界原 requestId 来源，预检/裁剪/隔离请求携带原批次 run/任务/起点；无源/独立测试不借用活动业务 run，Momo 展示路径标记 UNBOUND。writer 只承认当前候选、实际仍在盘、同子任务、序列递减的有界间接父链（512 身份、32 级），缺父/过限/过期继续兜底；B05/B07 现有用例保护。历史进程恢复写原 run 生命周期，OCR 来源附件/截图样本引用排除普通候选；会话样本、人工核验、独立 OCR、AI 上下文仍由原各自所有者保存，留待第五阶段关联冻结及 CAP 计量，不把独立存储当普通过程。其余无可验证来源 legacy 明确保留原兜底，未宣称穷尽生产者或完整取证；不据此淘汰。ER4-C CI 47368331568 SUCCESS。ER4-D：原 writer 在原 normalLimit/4 候选内一次写入已证实的普通过程行，保留原事务身份；明确读取/OCR 过程及无 incident 的精确成功 MODEL/SEND/OCR 终态可准入（原队列优先级保持，未证实或异常终态留关键通道）；已知未结 MODEL/SEND、失败、取消、错代、丢队列、超限或落盘/发布失败不替换旧槽。原子发布后分别累计边界及过程行/字节的发布与替换，AI 资源投影明确限定为已准入过程，旧报告缺失字段为 null。B05 原文件迁移候选父链压力正例、增加两主任务各100次过程覆盖、迟到/未决/超限/故障/封存唯一性；原边界证明和写失败测试保留。限制：无可证明关联的 legacy、独立附件/历史/样本仍走原通道，已知事务保护仅覆盖明确 typed MODEL/SEND，迟到不追补已发布槽，故障时候选释放至原兜底（第五阶段完整冻结待施工），不宣称全部过程取证或全局容量定标。ER4-D CI 47371086854 SUCCESS，真机 NOT_RUN。第五阶段 ER5-A：在原 incident 容量准入后、rolling append 之前读取仍在盘的当前/最近槽，按原 parentEventId、run、主任务、起点及有界间接链验证；原 BEFORE 预算内保留起点、精确事务及闭环过程，SAME_BUSINESS_CYCLE 不等于精确事务；capture.json 标明来源不可证明、读失败、可用行和冻结行、预算部分保留。复用原 timeline、截图/节点状态、历史复制、唯一导出，无新增存储或预算；B05 覆盖超出 recent 时间窗、跨 run/子任务间接父链、正常轮转后冻结不变。ER5-A CI 47373288096 SUCCESS。ER5-B：已接受恢复开端按原 run/task/generation 捕获原闭环起点，后续沿原事务键；原 Incident AFTER 在既有行/字节预算内继续接纳同一已冻结起点、已冻结同子任务父链或精确恢复事务证据，短窗关闭后拒绝无关/错代/跨 run、保留原窗口状态及实际行数，超限显式标记。取消全局 unresolved/activeCaptures 对所有新候选的否决，当前候选原起点关联事故仍阻断，实际故障与恢复事件原保护不变。原截图/节点/独立 OCR 附件按原精确触发关联保存；writer 与 AI 导出区分 POST_RECOVERY 节点与触发现场节点，恢复后节点须有精确恢复终态且不得冒充故障现场；未扩展采集或预算；无原来源、未冻结父链、独立 AI 上下文/样本附件无新增精确跨通道关联，真机仍 NOT_RUN。B05 回归超窗、错误来源、恢复终态与新候选隔离。ER5-B CI 47375242349 FAILURE（A09 两项：唯一 typed 转换调用及 observe→转换→recordInternal 顺序检测；动作安全及业务闭环通过，APK/CodeQL 跳过）。修复仅将恢复来源补充置于原唯一转换前，复用 input.toEvent() 原入口，保持 ER5-B 语义及原 A09 断言不变；修复 CI 47377322353 SUCCESS。ER5-C：原 writer 成功发布后，仅有原故障起点和精确恢复终态、同 run/主任务/权威 stage/generation、无已知队列丢失/切换/后续恢复抢占的首个新完整闭环可冻结；原 latest_evidence.json 保留终态并一次性纳入首个已发布槽的全部边界及预算内代表过程，复用原24KiB上限，边界不足/发布失败/来源不明/未完成显式状态，不以后续成功冒充首次。原 RECOVERY_BOUNDARY 仍按恢复后过程保存，不单独等同完整闭环。AI 导出复核终态、原起点、序列、代次及完整边界，独立展示首个闭环状态/路径；原历史复制和清单已包含该文件。B05 增加 AI/BROWSE 首个确认、错误恢复身份、旧恢复边界不冒充、队列丢失、阶段切换、首次发布失败、预算部分冻结、正常覆盖后原证据不变及导出回归。ER5-C CI 47380414517 SUCCESS。限制：无原起点或无精确恢复终态不归因，预算不足只保留全部边界和代表过程或显式缺失；非新确认的原恢复闭环、独立样本/AI上下文跨通道、真实设备取证及长时压力尚未等效验证，设备 NOT_RUN；第六阶段 ER6-A：原事务键外拒绝冲突/缺失的显式父根合并，歧义无源终态不结算；同事务不同故障原因、页代次、状态、结构化证据/异常摘要以有界8个变体分别累计（保留首个，淘汰非首最旧并计被省略次数），事务生命周期与原首次、峰值、连续计数不变。原 latest_evidence 在既有24KiB限制内保留最近触发与恢复终态，超限仅摘要，AI 导出核验事务/父根/序列并标记状态。B05 100次重复、原因/页面变化、不同根/事务、歧义终态与封存验证。ER6-A CI 47382452203 SUCCESS；第一批 ER6-B/ER4-5 留存补齐：原 FIFO 在确认同事务/内容及持久化成功后省略重复主日志详情，保留变化、终态与首次续接；最近截图/节点以内容摘要复用首次及有界变化槽，原预算、清单及历史路径不变，失败/忙/超限显式缺失；AI 上下文绑定原 run/task/cycle/request，导出哈希引用及历史按引用保留，OCR 既有精确关联保留，样本仅 run 配对/来源回调而非确证附件；正常闭环发布累计已准入发送观察、交接/图片验证及耗时，不代替业务计数权威。B05 增加重复现场及变体、内容损坏、跨通道历史回归，既有正常轮转测试补统计断言。CI PENDING，设备 NOT_RUN；未核验真实样本、全生产者及长时压力；CAP-A-D 与 CAP-E/ER8 留后两批。
- 统一观测专项第三批 UO-F/G：施工基线 `136dcce2d056c929c5c5912c5e91ba2df1822403`，新 CI PENDING。唯一综合导出入口/SAF 保存回读/清理及活动历史排除保持；封存清单原子发布，copy/receipt 前复核当前诊断及内层 AI 清单列出文件身份/大小/SHA-256，历史无哈希标记不冒充验证；独立异常副本同样检查，流式比较避免整文件读入。AI 投影不以 incidentId 单独证明非 OCR 节点、callback 不只凭 hash 跨 run/task，缺失计数为 null、无 events 或决策省略为 INDEX_PARTIAL。B05 现有测试增加同长篡改、内层哈希错配、恢复正例、节点错窗、缺失计数及 A09 顺序断言；先前截图迟到、终态错代、来源隔离、原回读/清理和三个业务黄金入口继承原门禁。本轮未单独执行生产变异注入或真机，不冒充拦截成绩；新 CI 待验证。
- 专项处置边界：已完成三批核心施工，未核销事项 AIOBS-001/002/003/004/005/006/007/008/009/010/011/012、OBS-CLOSURE-001/002/003、R10-003 等按原编号保留。明确剩余：关键 legacy/Logcat 生产者完整覆盖、设备截图/节点/权限/跨代、长期总盘/内存/时延、历史兼容和 SAF 真实回读验证；无设备及独立压力/退化证据不宣称 100% 取证或全部关闭。新 CI 后仅按实际失败或明确缺口处置，不重复扩大台账或另建入口。

## 最近结项及继承证据

- 全仓测试有效性收敛专项：七项施工进入收尾，工程验证与实际性能目标已取得证据。Python 103.090→27.477秒（73.35%），Gradle 157→70秒（55.41%，不同CI运行器/缓存状态，非严格受控基准）；100任务中缓存39→64，6个测试进程实际运行，14/15个Kotlin编译任务命中缓存。施工前2416→2406个Kotlin入口（10个取消独立执行，其中4个原runtime方法仍由黄金入口调用），Python 286不变。测试源码54份不变，3736997→3741133字节（+0.11%）；XML用例累计10.184→13.762秒，维护工时及全部契约等效未证明，不宣称五项目标全核销。
- 最终隔离退化复验：与当前PP-DEV Git blob一致的5份生产组件，原三类退化（重复收据、错误返回联系人、单帧返回稳定）由6个独立/原黄金提取片段拦截，原始与恢复均通过；追加空确认收据、持久化拒绝仍返回成功、忽略返回位置三类各1个组件探针，原始/退化/恢复均符合预期。非完整现行黄金链路变异或Android真机。当前完整黄金入口及原有负向架构检测由[CI 47160969105](https://github.com/ttiaogou/FRDM/actions/runs/47160969105)验证。业务门禁使用同blob检测器、当前286份报告副本及现行清单代表性投影注入13项（黄金失败/跳过/缺失/重复映射、3个修正组件缺失），全部阻断且恢复通过；完整清单由CI通过。
- BGP-AUD-001 保持OPEN：施工六的3个修正入口在当前CI通过；固定10条剩余历史身份补回7条（两处类迁移、三条runtime事件、两条横向滑动）。2651项中2648条已关联当前执行入口，3条旧模型契约未取得完整目标；不等同于逐断言语义等效。最终增量对账及复验包 `PP-DEV-phase7-final-verification.zip` SHA-256 `d518bebb135d1ea26ad24d2289235fd693d11295ce195062b14fbf934c650f89`；`phase7_historical_delta.tsv` SHA-256 `a8cb45734421b204b3075c576b269cb250ace8785e92bc68ae698bed5afd9fcc`。原主TSV不覆盖，旧最终分类副本未找回。详见审计台账。
- 本专项停止扩大候选及重复全仓盘点；工程通过不等于设备验收、完整Runtime退化或历史语义全部核销。以后依现行第15分片维护新增/修复的独立失败边界，不恢复原5.4同形断言流水。C11/C21/C22、OCR跨版本接线及原盘点差异继续原编号跟踪。

- AS-A~G有限断言治理结项（非全仓断言等效证明）：A移除伪造串联轨迹，补真实浏览工作流组件；B限定首帧断言退役及UUID关联修复；C 24处日志驱动条件替换，45处runUntilLog、95处反射明确保留；D 5份架构测试加强检测，286方法不变；E明确处置、不再扩充；F本轮13/13；G撤除临时工作流并归并台账，正式CI及生产/测试源码与已验快照一致。三黄金入口/13组能力保持，6份Kotlin测试、5份Python测试、1份证据映射、1份生产诊断UUID修复、2份治理文档净变更。历史有限证据及保留理由见[AS-A至E完整处置及历史证据](https://github.com/ttiaogou/FRDM/blob/be62d0054b67433ec4c81b1751ceb96c89d6bee9/docs/audits/AUDIT_REGISTER.md)。 专项执行SHA `963e7c9e2386d3cd1074caef9f82c759c3fcb26a`，[AS-F 47204722741](https://github.com/ttiaogou/FRDM/actions/runs/47204722741) SUCCESS，Browse 2/2、Runtime 3/3、Static 8/8均KILLED_ASSERTION；共同基线与恢复分别1/6/7项PASS，全部tracked_clean=True；F-D06/D08合法格式正例PASS。F-B01/B02各实际计数0→1断言失败；F-C01私聊quota前置负向断言1171失败，F-C02黄金招呼首次样本错误交还租约的直接断言及另一个日志等待断言失败，F-C03实际提交等待条件失败（9步），不宣称均为直接最终业务断言。F-D01~08各1个Python目标断言失败，非Kotlin编译或运行证明。证据artifact：browse [15774271164](https://github.com/ttiaogou/FRDM/actions/runs/47204722741/artifacts/15774271164) SHA-256 `2181b73819cbc7f04f7ac37add3037652077ae01f2353b3a1ad347e5642f1211`；runtime [15772044837](https://github.com/ttiaogou/FRDM/actions/runs/47204722741/artifacts/15772044837) `b22067d30f46263a486608cb1a750af6860aecb7be32271e387201257629e283`；static [15772469181](https://github.com/ttiaogou/FRDM/actions/runs/47204722741/artifacts/15772469181) `4d0c04eae356f58182e08f0d0c4322ca325fb6ca3c7ff9114f01b1a2fc613935`（Actions元数据digest及原始job日志核对，未下载独立重算，2026-12-17到期；固定执行SHA保留脚本与矩阵）。[正常CI 47204723280](https://github.com/ttiaogou/FRDM/actions/runs/47204723280) SUCCESS，286 Python/27.210s、Gradle 28s、287当前XML报告/13组业务证据、两debug APK；CodeQL及发布按原条件跳过。时间受缓存/运行器影响，不宣称断言治理带来加速。首次临时YAML启动失败无job，修复后仅一轮实际专项；历史EQ01/EQ02/LOG01及未受影响M系证据继承。 BGP-AUD-001仍OPEN仅承接既有未证实边界：2651项中2648历史身份关联、3条VisibleDraftFlowTest完整旧契约未核销，原分类工作副本缺失及C11/C21/C22等原冲突/OCR跨版本接线继续跟踪；私聊/招呼未证明同一完整模型-Adapter事务，浏览从已验证滚动边界开始且未实际打开第二卡片；设备NOT_RUN，不晋级PROTECTED、不宣称正式发布或全量等效。有限断言专项不再重开或重复验证，未来仅依据真实新增故障/变更维护。

## 未结边界

- 其他未核销事项、既有设备验收缺口、观测/资源/隐私风险、A08 保护及职责证据映射依[审计台账](AUDIT_REGISTER.md)维护；不得凭本轮文档调整关闭。R09-F F01–F12 原设备清单仍独立保留。

## 最近结项与历史追溯

- GOV-TEST-001 七阶段工程验收及其他已核销事项以[唯一核销索引](AUDIT_CLOSED_INDEX.md)为准，不重复登记。
- 去流水化前完整记录：[检查点](https://github.com/ttiaogou/FRDM/blob/3f6d03be42011755c23f07d506bca4d0a8aeaa3e/docs/audits/AUDIT_CHECKPOINT.md)、[审计台账](https://github.com/ttiaogou/FRDM/blob/3f6d03be42011755c23f07d506bca4d0a8aeaa3e/docs/audits/AUDIT_REGISTER.md)。原始施工、迁移、CI 修复和逐项证据均由固定 Git 历史追溯，不在本检查点继续追加流水。
