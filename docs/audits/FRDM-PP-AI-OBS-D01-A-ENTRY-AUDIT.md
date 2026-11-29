# FRDM PP — AI 运行观测与异常证据系统 D01-A 全仓入口与职责审计

- 审计日期：2026-11-29
- 仓库/目标分支：`ttiaogou/FRDM` / `PP`
- 冻结审计基线 HEAD：`24fdac0ea63f5b4d1790c167cb1c1c62f91b60a4`
- 基线 Git tree：`a989f838a26506e2a4fe081618cfceb9317e7073`（recursive tree 1239 entries，未截断）
- 任务边界：**静态只读审计及治理资料归档**；不实现 D01-B～E，不改运行行为、手势、页面指纹、采集阈值、持久化契约、安全门禁、测试及 CI。
- 同名历史消歧：治理检查点中较早的「D01-A」是**节点导出/检查器收敛项目**的只读审计；本文是新「**AI-First Runtime Observability**」计划的 D01-A，不覆盖、更名或倒退历史 D01-B～F 的成果。
- 证据级别：`CONFIRMED_SOURCE` 表示实际读到的代码事实；`CANDIDATE` 表示风险但未证明运行中异常；`NOT_VERIFIED` 表示缺少全量动态调用图、真机或压力测量。不得将绿 CI 当成性能/真机证明。

## 1. 需求理解及审计结论

目标不是新增平行日志/异常系统，而是核实**现有唯一入口、所有者、线程、时间线及有界资源**，为后续统一事件契约、因果关联、资源调度、双层缓冲和异常证据能力提供无行为变更的迁移顺序。

**核心结论：已有成熟骨架，不应重建。** 
- 运行日志已经有 JSONL、事件序号/时间戳、去重、容量预算、优先级 lane、有限队列、后台单 writer、异常前后文、节点异常证据、恢复事务与历史封存。
- 页面观察已有统一调度，却**不等于**所有读取消费者共享同一次快照。
- 业务样本、运行诊断、异常节点、实时可视化已按用途分工；不能把它们简单视为待删除的“重复组件”。
- 用户验收的两人配额/交替、拦截自动恢复等业务合同必须持续执行，不应因采集重构受到影响。

## 2. 入口与正向调用链（源码证据）

| 通道 | 当前实际调用/职责链 | Owner / 边界 | 证据 |
|---|---|---|---|
| Android 无障碍事件 | `FreedomAccessibilityService.onAccessibilityEvent` → `AndroidAccessibilityEventForwarder.accept` → `AndroidAccessibilityEventPipeline.processEvent/processNormalized` → `UnifiedAccessibilityEntry`/现有任务、观察订阅 | `OWN-01`，Service 是平台转发入口，业务不得新增第二入口 | `FreedomAccessibilityService.kt:247`; `AndroidAccessibilityEventForwarder.kt:26`; `AndroidAccessibilityEventPipeline.kt:17-53,91-185` |
| 页面观察 | `PageObservationCoordinator.signal` → 各 channel 的 debouncer 和回调 → 每条 channel 自行读取只读快照 | `OWN-05` 负责合并/调度而非独占快照 | `PageObservationCoordinator.kt:9-12,77-115,121-159` |
| 节点读取 | Android Gateway/根节点访问 → `AndroidNodeSnapshotReader.inspectRoot` → 有界、不可变结构快照 | `OWN-05/14/32`，Android 节点引用不流入 core/business | `AndroidAccessibilityGateway.kt:70-88`; `AndroidNodeSnapshotReader.kt:25-49,243-324` |
| 聊天页面及普通样本 | `MomoSocialAdapter` 页面检查/节点检查 → `MomoChatSessionSampleStore.recordNodeTree` → `MomoChatSampleNodeTreeStore.record` | 业务样本由 sample store 持有；非异常取证 owner | `MomoSocialAdapter.kt:6076-6119,4674-4705`; `MomoChatSessionSampleStore.kt:525-534` |
| 监控预览 | `AndroidMonitorPreviewScheduler.scheduleBrowseScan`（350ms 防抖）→ 现有 active window 预览 | 监控摘要/实时可视化与历史样本不同；历史旧缓存已退役 | `AndroidMonitorPreviewScheduler.kt:6-32`; `RESPONSIBILITY_MAP.md:OWN-32` |
| 截图/OCR | `AndroidAccessibilityGateway` 内 `AndroidScreenshotCaptureCoordinator` → 截图限流/悬浮层租约 → frame 所有权转给调用者并由其 close；OCR host/plugin 分别管理在途 IPC 和引擎 | `OWN-14/28/29`；截图可与节点采集时间不同 | `AndroidScreenshotCaptureCoordinator.kt:12-24,63-68,98-156,201-225`; `RESPONSIBILITY_MAP.md:OWN-28/29` |
| 普通日志 | 各业务/平台生产者经 `RunDiagnosticsPort` → `RunDiagnosticsManager.recordInput/recordStructured/recordException/recordLog` → `RunDiagnosticEventJsonCodec`/字段预算 → 后台 writer → `RunEventRollingStore` | `OWN-30`，诊断存储与监控 UI 分离 | `RunDiagnosticsManager.kt:35-39,237-264,381-437,695-825` |
| 异常事件前后文 | writer 顺序写前调用 `RunIncidentEvidenceStore.observe(event,recentEvents)` → 触发/去重/冻结前文/后续追踪/恢复结果 → incidents | `OWN-30`，异常是证据事务，不能代替业务恢复事务 | `RunDiagnosticsManager.kt:891-896`; `RunIncidentEvidenceStore.kt:22-26,133-258,334-345` |
| 异常页面节点 | `MomoSocialAdapter.captureAnomalyPage` → 当前窗口复核 → `Gateway.inspectActiveWindow`（480 节点/48 深度/300ms；无文本）→ `RunDiagnosticsManager.recordPageAnomaly` → 同诊断 writer → `RunIncidentEvidenceStore.recordPageEvidence` | `OWN-05/30/32`；已存在独立配额、去重、限时；不应另建异常读取循环 | `MomoSocialAdapter.kt:502-519`; `RunDiagnosticsManager.kt:290-329`; `RunIncidentEvidenceStore.kt:74-128` |
| 历史与综合导出 | 诊断运行封存/历史证据保留 → 样本 archive seal → `SessionSampleArchiveManager.createExportBundle` 等唯一组合 ZIP/完整性回读与保护性清理 | `OWN-30/31`；原单入口已收敛，不重新引入诊断/节点专属 ZIP | `RunDiagnosticsManager.kt:1219-1242`; `SessionSampleArchiveManager.kt:92-170`; `AUDIT_REGISTER.md:D01-008～011` |

**反向边界及保护：** Service 的事件回调不拥有业务决策或 UI 写权；`RunSessionCoordinator`、`TaskCoordinator`、`UiWriteAuthorization` 继续持有运行代次、任务与动作权威；事件记录、异常快照及导出均不能改变当前页面真实性、操作门禁、手势或业务恢复结论。参考 `AGENTS.md` 现行 §0 与 02/03/10 分片、`BUSINESS-REGRESSION-PROTECTION-POLICY.md`。

## 3. 线程、资源和持久化所有权

| 对象/资源 | 已确认实现 | 风险与未验边界 |
|---|---|---|
| Android Service 主线程 | `FreedomAccessibilityService` 持主 Looper Handler；事件经同步 forwarder/pipeline；页面扫描可能由现有 scheduler 回调驱动 | `CANDIDATE`：没有全量运行线程追踪/StrictMode，不能断言所有样本写入均在后台或主线程 |
| 结构节点快照 | `AndroidNodeSnapshotReader` 有 maxNodes、deadline、深度及节点回收；Gateway 在 Android boundary 使用临时节点引用 | `CONFIRMED_SOURCE`；窗口变化后不可复用过期节点，不能为降低采集而放宽新鲜度 |
| 截图资源 | ScreenshotCoordinator 控制限流、overlay 可见性租约、截图 callback、hardwareBuffer/Bitmap 释放、frame.close | `CONFIRMED_SOURCE`；持有时间和真实机型负载仍需测量 |
| 诊断写入 | `RunDiagnosticsManager` 的 `ArrayBlockingQueue` + 1 个 `Freedom-RunDiagnosticsWriter` + AbortPolicy；lane 保留关键事件空间；后台 finalizer 等待封存 | `CONFIRMED_SOURCE`：不是“完全无异步机制”；`CANDIDATE`：调用线程内仍执行签名、脱敏、字段编码和锁操作，需测 P95/P99 |
| 事件滚动存储 | `RunEventRollingStore` 正常/警告/严重/生命周期 lane；分段轮换及上限，最终 seal 合并 | `CONFIRMED_SOURCE`；与业务样本的预算在不同 owner |
| 上下文缓冲 | `RunDiagnosticsManager.ActiveRun.recentEvents:ArrayDeque`；`addRecent` 按 `MAX_RECENT_EVENTS` 条数覆盖 | `CONFIRMED_SOURCE`：已有单层近期缓存；暂未验证按字节/时间三重限制及两级隔离 |
| 异常证据 | `RunIncidentEvidenceStore` 按 triggerLevel + transactionKey 判定，有限 32 包，保留 fatal/error 配额；记录 before/after、transaction、页面结构证据 | `CONFIRMED_SOURCE`；`CANDIDATE`：事件 writer 队列拥塞时 `incidentQueueRejected` 计数增加，异常触发前文不能宣称必定无损 |
| 节点异常证据 | `RunIncidentEvidenceStore.recordPageEvidence` 只写不含正文结构化 JSON，签名去重并限定每文件大小 | `CONFIRMED_SOURCE`；触发之后才获取的当前窗口快照未必等同触发瞬间，需标相位/时延 |
| 普通节点样本 | `MomoChatSampleNodeTreeStore.record` 同一 snapshot 执行 NodeDumpFormatter JSON/TEXT/XML 三次，再临时写盘、索引/差异追加/manifest 提交，失败恢复 | `CONFIRMED_SOURCE`：有实际三格式冗余编码/写入；`CANDIDATE`：调用点是在页面观察链，具体线程与卡顿未实测 |
| 历史保留 | `RunDiagnosticsManager.pruneHistory` + `RunIncidentHistoryStore.preserve/prune`，导出与历史锁配合 | `CONFIRMED_SOURCE`；端到端包含样本、诊断、临时/截图/独立保留异常的总盘额仍需验证 |
| 存储脱敏 | `RunLogBudgetPolicy.redactSensitivePayload`、节点 dump `includeText=false`、导出完整性 hash | `CONFIRMED_SOURCE`；原始截图/OCR 和独立样本含敏感内容，隐私分级需另审，不认定“全部已脱敏” |

## 4. 已知能力与缺口（明确事实/假设）

### 当前明确已具备

1. 结构化 `RunDiagnosticEvent`、codec、事件编号和运行时间，`RunDiagnosticsManager` 可接收 legacy 与 typed 事件。
2. 标准 JSONL 事件、单记录字段限额、去重、日志 lane 预算、有界 writer 队列、队列丢弃计数和历史封存。
3. 有限近期上下文、异步异常触发、异常前文/后文、恢复状态、异常结构节点独立预算及证据包索引。
4. 异常节点快照由现有 Gateway 限时读取，节点被复制为值对象，持久化由诊断 writer 负责。
5. 普通业务样本、可视化、异常证据及唯一综合 ZIP 导出各自保留用途；先前独立节点 ZIP/旧缓存/旧检查器已按历史 D01-B～F 退役。
6. 正常业务已由用户真机行为基线确认并与现有 JUnit/架构测试映射；CI 通过并非完整 Android E2E。

### 缺口与风险登记（本阶段不实施）

| 新编号 | 事实证据 / 未证明点 | 状态/风险 | 建议归属下一子任务 |
|---|---|---|---|
| AIOBS-001 | `PageObservationCoordinator` 只管 channel 合并，channels 自行读快照；尚无同一窗口跨消费者真实重复读取计量 | CANDIDATE / 中；不等于已发生高频重复 | D01-D 先补观察关联/读次数，评估可安全复用的不可变证据，不共用失效 Node |
| AIOBS-002 | ordinary sample `recordNodeTree` 同步三次 dump/多文件写盘，沿页面观察调用；缺调用线程、耗时 P99、字节样本 | CANDIDATE / 高；**三格式写入本身已确认** | D01-E 先测线程和 I/O；审核所有读取/导出消费者后决定是否延迟派生 TXT/XML |
| AIOBS-003 | 现有 `recentEvents` 一条 deque；按条数截断，未验证关键/高频隔离与字节、时间限制 | OPEN / 中，功能差距而非故障 | D01-E 在既有 owner 内分层和有界，保留目前异常窗口语义 |
| AIOBS-004 | 结构事件已有 runId/taskId/traceId/actionId，但多来源的 observation/capture/request/parent 因果 ID 不一定贯穿 | CANDIDATE / 高；不得凭字段名推断全端到端缺失 | D01-B/C 建 schema vN 和实际生产者/消费者映射，兼容历史 JSONL |
| AIOBS-005 | 异常页面 `captureAnomalyPage` 是触发后重新读取；有严格窗口核验，但未统一声明 PRE/AT/POST 与延迟 | OPEN / 高，语义缺口，不宣称证据错误 | D01-C 与 D02-B/C 明确 evidence phase、captureDelay/窗口世代、截断与丢失原因 |
| AIOBS-006 | `RunDiagnosticsManager` 先经有界 FIFO；队列满可能拒绝 incident，已有 rejection stats | CANDIDATE / 高，风险可见未实测丢证 | D01-E/D02-A 设计单独关键事件保护/故障最小记录；禁止主线程同步兜底 |
| AIOBS-007 | 每个 run 的 event/error/incident、样本/图片和历史拥有各自上限；缺一次全盘综合预算覆盖证明 | CANDIDATE / 高 | D03-A 全部 root/活跃/临时/保留证据配额清查并压测 |
| AIOBS-008 | 现有 `RunLogBudgetPolicy.toEvent` 对 legacy 字符串做规则推断；typed 入口已存在；同类正常操作可被旧词推断为 WARN，历史 R11-002 已修部分 | CANDIDATE / 中；**复用现有 R11-002**，不得重开为新 bug | D01-B 优先 typed 生产者，并检查原 INFO/WARN 保护 |
| AIOBS-009 | 已建立 `RunIncidentHistoryStore` 及 previous-run recovery；强杀/OOM 时本地最近缓冲仍可能丢失 | CANDIDATE / 中；不保证异常完整保留 | D03-B 审核检查点频率/崩溃后缺口，不在主回调加同步 I/O |
| AIOBS-010 | 普通结构节点无正文、legacy 日志规则脱敏，但截图/OCR/会话样本与临时导出可含原始敏感内容 | CANDIDATE / 高，隐私边界未穷尽 | D03-D 数据分类、分权限导出、生命周期/清理契约 |
| AIOBS-011 | 现有监控 350ms 防抖与各业务新鲜节点读取目的不同；不能凭词法路径将其合并删除 | CANDIDATE / 中 | D01-D 量化采集源、观察序列和资源拥有者，保留业务新鲜度 |
| AIOBS-012 | `RunDiagnosticsManager` 生产者在 caller 上执行字段推断/脱敏/序列化并持同步锁，writer 执行磁盘 I/O | CANDIDATE / 中；缺延迟直方图 | D01-E 真机 trace + StrictMode，基于数据定位阻塞而非凭结构猜测 |

## 5. 按代码调用路径确认的重复、冗余和老代码

- **真实重复输出已确认：** 同一普通样本树的 JSON、TXT、XML 三格式（`MomoChatSampleNodeTreeStore.kt:92-115`），随后相应三个临时文件与索引/manifest。需要核实消费者与兼容契约；**当前不得删除格式**。
- **多个快照读取入口是职责分工，非可删除证明：** 页面识别、消息检索、全局可视化、普通样本、异常页面、OCR 截图存在不同窗口新鲜度约束。只有同 `observationId`、相同窗口与允许的快照时效内才能讨论复用；手势前目标必须实时重取。
- **多个存储根是已存在的数据职责，不应并为一个大日志：** `MonitorStore`、诊断 JSONL、普通业务样本、历史 incident、截图 OCR。优先统一关联、保留策略、导出索引，而不是混合状态/生命周期。
- **历史已退役，不重建：** LatestAccessibilityNodeDump、独立节点 ZIP、旧 Activity inspector 等见旧台账 D01-001～014；它们的冻结逆向测试不是运行时“旧实现”。
- **已知候选保留：** `D01-013/014`、`R09G-G01/G03/G04/G05/G06`，仍需专门因果及可达性证明。语法相同的 recycle/sha256 等不同资源域方法不是语义重复。此次**零删除候选获确认授权**。

## 6. 迁移清单与实施先后（本轮只审计）

| 阶段 | 施工范围（优先复用 owner） | 前置证据/门禁 | 本轮结论 |
|---|---|---|---|
| D01-B | `RunDiagnosticsPort`/core `RunDiagnosticsModels`/codec 的 typed event 合同：schemaVersion、跨模块事件分级与 source；保持 legacy 兼容 | R00/R01、R08 诊断回归、R11 legacy 分级测试、现有用户业务黄金链 | **待授权实施** |
| D01-C | 在既有 page observation / run diagnostics 串联 observation/capture/action/request/incident 与 monotonic 时间；记录 SNAPSHOT phase | 不更改页面 fingerprint、WindowRef、新鲜度与授权；先确认所有消费者 | **待授权实施** |
| D01-D | 核对 `AndroidAccessibilityGateway`、`AndroidNodeSnapshotReader`、截图/OCR、监控预览、sample/incident 的资源预算和真实读取频率；同 snapshot 值对象可按时效安全共享 | 先采集 per-channel 读次数、耗时与窗口代次；不共享 Android Node、Bitmap 或旧坐标 | **待授权实施** |
| D01-E | `RunDiagnosticsManager` 现有 writer/recent 细化：双层有界缓冲、异步样本持久化评估、队列背压/保真统计 | 性能压测、incident 取证完整性及现有封存/ZIP 消费者；避免新 manager 和改变普通 sample 语义 | **待授权实施** |
| D02-A～F | 用已有 `RunIncidentEvidenceStore` 增强异常触发/前中后取证与 AI 导出协议 | R10-B 真实节点证据、R11-B 误判反例、恢复事务正确性 | **不在 D01-A 动工** |
| D03-A～G | 总盘配额、崩溃重启、采集健康指标、敏感数据、旧入口治理和真机长跑 | 设备资源与真实 ZIP 实测；用户批准调整存储契约后实施 | **不在 D01-A 动工** |

**推荐施工次序：** D01-B typed contract → D01-C 因果时间线 → D01-D 资源观测/读取去重 → D01-E 有界缓冲及持久化评估。每子任务只触碰直接相关文件、提交/完整 CI；批次进行 APK 真机/长跑联合验收。若涉及改写已有存储/归档契约，另行明确风险及旧数据迁移。

## 7. 回归保护及验证边界

1. 2026-11-29 用户正式确认的两份真机正常轨迹为业务行为基线：PRIVATE 2→GREETINGS 2→PRIVATE 2 的循环、被确认发送后唯一收据、拦截开关 ON 正向证明、拒绝/取消的自主恢复及正确计数；不可为降低事件量而改变现有 trace、业务时序或计数。
2. 当前 `BUSINESS-REGRESSION-PROTECTION-POLICY.md` 仍指出：APK CI job 只依赖 arch-guard，而单测并行；需检查**整条完整 CI**，不能看到 APK 上传就宣称交付 PASS。
3. 静态审计没有运行 Android StrictMode、线程采样、24/72h 真机或 OCR IPC 性能试验；相关结论均为 CANDIDATE/NOT_VERIFIED。
4. 该文档与治理表格不制定新架构，也**不授权**后续施工或删除；只记录源代码证据和迁移清单。

## 8. 变更/交付纪律

- 本轮新增本报告；同步治理 `AUDIT_REGISTER.md` 记录新增审计候选、`AUDIT_CHECKPOINT.md` 记录基线/范围/CI。
- `RESPONSIBILITY_MAP.md` 现有 OWN-01/05/14/28/29/30/31/32 **权威所有权没有变化**；本次是补证，不为“填表”而改写职责及状态。
- 不更改 `AGENTS.md`、`README.md`、应用源码、测试、Gradle、CI 或现有日志/资源预算。
- 后续子任务只在真实生产实现已证实变更后更新对应 OWN；用户设备验收及历史候选不会自动变为 CLOSED。
