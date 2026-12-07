# OBS-AUDIT｜观测系统物理隔离事实审计报告

## 1. 固定基线与范围

- 仓库：`ttiaogou/FRDM`
- 分支：`PP-DEV`
- 固定 HEAD：`fe0b957bb6e327a322b9a339850e4df17013be19`
- 远程：`https://github.com/ttiaogou/FRDM.git`
- 审计目录：`docs/tasks/active/observation-physical-isolation/`
- 生产代码、测试、工程规范：本轮零修改
- Git 提交/推送：本轮零提交、零推送

基线通过 `git ls-tree -r --full-tree HEAD` 固定，共 769 个受跟踪对象：438 个生产源码对象、32 个生产配置/资源对象、50 个测试对象、192 个文档对象、57 个其他对象。`01-baseline.tsv` 对全部 769 个路径逐一登记，并记录 blob SHA、scope 和排除理由；生产审计范围为 470 个对象。

## 2. 已执行审计路径

### A｜完整范围

已生成 `01-baseline.tsv`。路径集合与固定 HEAD 的 Git tree 一致，blob SHA 逐项核对一致。生产源码、生产配置/资源、测试、文档和其他对象分别统计，未把测试或文档混入生产分母。

### B｜正向提取

从诊断入口、MonitorStore、事件/Incident、Observation、Evidence、截图/节点树、AI/OCR 诊断、滚动存储和导出线索追踪到 10,140 条源码级候选锚点，生成 `03-components.tsv`；以行级锚点保留混装文件中的观测候选，不把整个大文件直接判为纯观测或无关。

### C｜反向全仓扫描

`02-coverage.tsv` 覆盖全部 470 个生产范围对象。无观测关键词的文件仍登记，并写明负向证据而非直接排除。对可读文本执行职责词、I/O、状态、序列化、动态引用和资源线索扫描；二进制或不可直接解析对象保留限制说明。

### D｜调用与状态核实

生成 `04-dependencies.tsv`（1,396 条关系候选）和 `05-state-ownership.tsv`（4,299 条状态候选）。已登记调用/实现/构造/回调/文件/异常/资源等关系线索，以及声明、读取、写入、生命周期和并发待核实项。状态表中的 `UNRESOLVED_STATIC_OWNER` 不是归属裁决，而是明确要求 Chat 复核的事实缺口。

### E｜交叉对账与逻辑剥离反证

生成 `06-candidates.tsv`，登记 6 类候选：混装、反向控制、重复实现、遗留旁路、状态所有权不明、动态引用。候选仅记录事实和待核问题，不给出删除或退役结论。当前发现多个超大混装宿主，包括 `AiReplyObservationRuntime.kt`、`AiReplyDraftCoordinator.kt`、OCR 宿主和 `MomoSocialAdapter.kt`，不能按文件整体迁移或删除。

## 3. 重点事实锚点

- `AiModelCallDiagnostics.kt` 与 `AiReplyRequestTrace` 存在于业务 AI 目录，必须区分模型失败事实是否参与业务决策，以及哪些字段只是诊断记录。
- `RunEventRollingStore` 在 app 数据层有大量读写、封存、容量和历史行为；现有测试覆盖较多，但测试覆盖不能替代生产调用链和状态所有权审计。
- `AiReplyObservationRuntime.kt` 当前约 11,351 行，架构检查将其列为职责凝聚度审查对象；该文件同时承载业务运行和观测候选，不能物理整体归入观测模块。
- 现有架构边界检查通过，说明当前已登记的模块依赖、Gesture、Recovery、Observation 注入和测试治理门禁未被静态规则判定为越界；这不等于观测物理隔离已完成。
- 反射、动态加载、IPC、DataStore/File/Zip、资源和生成规则均保留为需要逐项核对的边界；静态文本不能证明动态注册或外部产物不存在。

## 4. 机器校验

`verify-audit.py` 当前结果：

```text
HEAD=fe0b957bb6e327a322b9a339850e4df17013be19
TRACKED=769 BASELINE=769 PRODUCTION=470
COMPONENTS=10140 EDGES=1396 STATES=4299 CANDIDATES=6
PASS
```

现有架构测试：315 项通过。`python3 tools/architecture/verify_boundaries.py --root . --show-advisories` 通过；输出保留了大文件职责凝聚度 advisory。机器通过只证明范围集合、blob、路径、锚点和表结构一致，不证明语义绝对无遗漏。

## 5. 未决与限制

1. 本轮没有 Kotlin/Java 编译器 AST/PSI 全语义索引；当前符号和行级提取基于可读源码、Git、`rg` 与 Python 标准库，重载解析、隐式委托、泛型绑定、跨模块实际类型和部分扩展函数需 Chat 复核。
2. 没有运行真机、动态运行观测、IPC 对端、外部下载依赖或反编译生成产物；生成源码规则和运行时反射/字符串注册只能登记为限制，不能判定无引用。
3. `04` 和 `05` 中的静态关系/状态候选包含待语义核对项；`UNRESOLVED_STATIC_OWNER` 明确表示尚未作职责裁决，不能直接作为施工或删除清单。
4. `06` 的候选是审计候选，不是重复/旁路/退役确认；历史格式、失败传播、返回值对业务的实际影响仍需 Chat 对重点锚点做人工语义复审。
5. 未执行任何逻辑剥离后的生产变更、NoOp 替换、删除模拟、迁移、退役或回归施工。

## 6. 交付结论

当前交付状态：`FACT_AUDIT_PARTIAL`。

## 7. 补充阶段进度

### R1｜全仓实际职责核实

状态：`IN_PROGRESS_REWORK`。

在不重建 `01-baseline.tsv` 的前提下，已重新读取现有 470 个生产范围对象，补充 `02-coverage.tsv`：每个文件均有 R1 状态、包/类型、主要函数、主要字段、依赖入口、I/O 线索、路径职责域、负向证据和限制说明。可读源码/配置按文件实际内容提取；不可读二进制/资源按路径、类型和引用登记为受限项。R1 仅完成“每个生产文件的职责事实摘要”，不替代 R3 的真实调用链核实，也不替代 R4 的状态所有权裁决。

此前的 470/470 仅代表结构级预扫描，已撤销其完成资格。返工要求每个文件具备基于源码行为的职责说明；动态引用、生成产物、跨文件实际消费者和运行时返回值影响仍分别留给 R3/R4，但 R1 必须先把文件本身的入口、声明、输入输出、状态/I/O 和职责边界说清楚。

返工当前进度：470 个生产文件已重新读取并写入职责事实摘要；其中 156 个已完成模型语义阅读并标记 `R1_SEMANTIC_REVIEWED`，314 个仍保留既有结构级结果 `R1_REWORKED_STATIC`，`R1_NEEDS_MANUAL` 已清零。R1-A 覆盖 22 个 App 宿主、适配器、数据、样本归档和 OCR 边界文件；R1-B 覆盖 55 个浏览、私聊、收到的招呼、AI 回复、消息/联系人、手势和恢复业务文件；R1-C 覆盖 23 个 Core 无障碍、节点、事件、诊断契约和页面运行时文件；R1-D 覆盖 14 个手势运行时与 OCR 插件文件。已确认：手势编译/执行链和 OCR 引擎/模型/FD 解码属于业务或公共执行边界；手势可视化和 OCR 诊断仅是旁路，但仍有外部契约；不能按 `Observation`、`Evidence` 或 `Diagnostics` 命名整体迁移。R1 的人工补齐对象已完成，但整个 R1 仍不能宣布全仓语义完成：314 个 `R1_REWORKED_STATIC` 对象需复核其是否具有充分语义证据；混装文件的调用链和状态所有权仍分别留待 R3/R4。

## 8. 六阶段强制问题与当前完成边界

本专项后续阶段必须分别回答：

1. R1：每个生产文件实际上负责什么？
2. R2：属于观测系统的代码具体在哪里？
3. R3：谁调用谁？调用结果是否影响业务？
4. R4：谁持有状态？谁读取、谁修改？
5. R5：哪些代码混装、重复、残留或越权？
6. R6：剥离观测代码后，剩余代码是否还有遗漏？

当前 R1 的返工状态为 `IN_PROGRESS_REWORK`。只有 470 个生产文件逐项达到职责事实标准后，才能回答第 1 个问题；它仍不能替代第 2–6 个问题。R2–R6 必须继续补充符号归属、真实调用链、状态读写、问题证据和剥离反证，之后才能将专项状态提升为 `FACT_AUDIT_READY_FOR_CHAT_REVIEW`。

## 9. R2 补充进度

状态：`IN_PROGRESS`。

已从 R1 已核实的关键宿主和协议锚点开始进行模型语义级符号提取，新增 36 条带源码锚点的 R2 组件记录，覆盖：

- `RunDiagnosticsManager` 的运行诊断生命周期、日志/输入/OCR证据入口；
- `MonitorStore` / `MonitorStoreRepository` 的运行授权与显示日志混装；
- `RunEventRollingStore` 的滚动写入、预算、淘汰、封存；
- `RunIncidentEvidenceStore` 的 Incident、截图、OCR源、页面证据和恢复；
- `RunIncidentAiExport`、样本ZIP完整性与中断恢复；
- `AiModelCallDiagnostics`、`AiReplyRequestTrace`；
- `AiReplyObservationRuntime` 中观测接线与业务/恢复状态混装；
- `NodeSelectorDiagnosticsBuffer` 的节点选择解释缓冲。
- `RunDiagnosticsModels`、诊断分析器、Incident 分类/证据策略；
- OCR host/plugin/API 的诊断 channel、origin index、pipe relay 和跨进程 wire 契约。

这些记录回答“观测系统代码具体在哪里”的初步符号级事实，但调用者、返回值业务影响和状态全部读写仍分别属于 R3、R4，尚未提前核销。

本批新增 8 条符号归属裁决，覆盖弹窗决策、Android页面事实模型、动态卡片选择、动态/视频指纹、动态手势目标、图片发送结果判定、拦截恢复策略和导航目标定位。已明确：其中图片发送 `EvidenceInspector` 属于业务发送闭环，不能因名称含 Evidence 迁移到观测目录；页面模型属于公共业务事实契约；动态卡片/指纹/导航结果参与业务安全门；只有后续调用链和状态核实完成后，才能形成最终迁移边界。

## 10. R3 补充进度

状态：`IN_PROGRESS`。

已开始从 R2 已核实组件反向搜索真实生产调用者，重点核对构造注入、直接调用、回调、异常和返回值消费；R3 不把同名文本命中当作调用关系，所有关系必须回到调用点和控制流。当前尚未形成 R3 完成结论。

此前 32 条关系基础上，本批新增 6 条真实关系，覆盖 `MonitorStore` 运行授权/日志投影、`MonitorStoreRepository` 转发、无障碍服务生命周期、独立 OCR 测试以及样本导出观测回写。已确认运行授权和生命周期协调存在反向控制，普通日志/导出回写主要影响证据投影和可追溯性；当前累计 38 条语义核实关系。R3 尚未完成全部观测组件和全部实际调用点覆盖。

R3 已收敛为一个剩余调用链闭合小批次，详见 `R3-remaining-batch-task.md`。剩余范围分为五组：诊断管理器剩余直接调用、Incident/截图/节点证据消费者、AI观测回调、样本归档/恢复/导出，以及动态/IPC/资源/字符串入口。后续按这五组连续补齐，不再零散扩展 R3 范围。

### R3.1 进度

R3.2 已新增 `R3-E-072` 至 `R3-E-074`，完成 Core 诊断符号、R2 业务适配符号以及端口/构造注入/函数引用的正向调用闭合：节点缓冲、诊断分析/分类/证据策略、诊断模型，带 Evidence/Policy/Fingerprint 命名的业务符号，以及 AppCompositionRoot、AI runtime、手势运行时、OCR host、截图注册和诊断 listener 接线均已找到实际生产消费者。当前累计语义关系 74 条，其中 71 条已确认（含当前树负向确认），3 条为外部/发布产物边界 `EXTERNAL_UNVERIFIED`。R3-2 的正向接线清点完成；本批只确认“谁调用谁”和注入存在性。诊断准入/分类/证据结果、回调返回/异常是否反向改变业务恢复或动作，统一留待 R3-3，不在本批提前核销。

### R3-3 返回值、异常和业务影响

本批新增 `R3-E-075` 至 `R3-E-080`，完成核心返回值/异常传播分类：

1. `MonitorStore` 的 `isReadyForRunStart`、`beginRun`、授权回滚和 `finishRun` 属于运行授权事务，失败会拒绝启动、撤权或回滚，不能按普通观测旁路删除；
2. 独立 OCR 测试的证据准入、输入封存和结束封存失败只影响测试证据/UI，不影响正常 OCR 或聊天业务；
3. 普通诊断记录、显示投影、AI context 证据和故障截图失败只减少观测证据，不改变业务动作结果；
4. `RunIncidentEvidencePolicy` 当前调用链只参与证据准入、分类、统计和导出，尚未发现直接控制私聊/招呼/浏览执行器的调用者；方法名中的 `blocked/admission` 仍保留为 R5 反向控制风险；
5. AI 模型业务结果由 `evaluation.status`、重试门禁、上下文复核和保守回复决定，`callDiagnostics` 仅提供失败元数据；
6. 证据写入异常通常由降级/计数吸收，但运行 ready/begin/finish 和显式授权事务必须保持 fail-closed。

R3 语义关系累计 80 条，其中 77 条已确认、3 条为外部或未完全可核销边界。R3-3 已完成核心返回值和异常影响闭合；剩余工作转入 R3-4 的反向、动态入口、资源文件与外部 IPC 最终对账。

范围完整性和机器结构校验已完成；正反向候选、调用关系和状态候选已集中登记。但由于存在未解析的动态/生成/外部边界，以及大量混装文件和未决状态所有权，当前资料适合交由 Chat 进行职责裁决和重点语义复审，不应标记为“语义 100% 无遗漏”，也不具备直接进入物理迁移、删除或退役施工的授权条件。

## 11. R4 补充进度

R4 已开始进行状态所有权语义核实，新增 5 条已确认状态记录，覆盖：

1. `RunEventRollingStore` 的 writer-owned 分段、candidate/latest 证据槽及封存生命周期；
2. `RunIncidentEvidenceStore` 的 incident transaction、截图票据、OCR 源帧/节点树槽及终态；
3. `NodeSelectorDiagnosticsBuffer` 的进程内有界环形缓冲、同步访问、清空和导出生命周期；
4. `MomoChatSessionSampleStore` 的样本运行目录、消息索引、节点诊断归档和清理关系；
5. `RunDiagnosticsManager` 的 active run、writer、ready/begin/finish 状态及 MonitorStore 消费关系。

当前 R4 仍未完成全量状态覆盖。已有静态候选中的 `UNRESOLVED_STATIC_OWNER` 仍不能视为归属结论，后续继续按实际读写和生命周期补证。

### R4-1 运行与诊断生命周期状态

本批新增 `R4-S-006` 至 `R4-S-009`，完成运行授权与诊断生命周期核心状态核实：

1. `MonitorStore` 实际持有持久化运行授权、停止撤权栅栏和进程内 fail-closed 门；这不是可迁移的观测状态，必须保留启动、停止、回滚和重启恢复语义；
2. `RunDiagnosticsManager` 持有 active run、writer 生命周期、证据准入、资源/失败计数和封存状态，并负责 ready → begin → writing → finish/seal → clear 的全局顺序；
3. `RunEventRollingStore` 持有诊断滚动段、候选/最新槽位和已发布统计，属于观测状态，但其封存文件格式和导出读取者构成迁移依赖；
4. `RunIncidentEvidenceStore` 持有 open capture、证据事务、截图 ticket 和封存状态；业务事件只提供身份来源，capture/transaction/screenshot 状态不等同于业务事务结果；
5. 已确认生命周期并发边界：manager 串行化全局 run 生命周期，rolling/evidence store 分别持有内部可变缓冲，过期 run/lease 写入必须被拒绝，封存后不得接受迟到结果。

R4-1 完成运行与诊断生命周期核心状态闭合；R4-2 继续核实业务采集、OCR、截图、节点缓冲及样本归档的共享状态。R4 总体仍未完成，未解析的静态状态候选不能据此视为已归属。

### R4-2 业务采集、OCR、截图与样本归档共享状态

本批新增 `R4-S-010` 至 `R4-S-013`：

1. `NodeSelectorDiagnosticsBuffer` 是进程级共享诊断环形缓冲，由招呼页面检查器写入、样本归档清空/导出、诊断管理器计量读取；页面查询结果本身仍属于业务输入，不等于缓冲状态；
2. `MomoChatSessionSampleStore` 持有样本运行索引、目录关联和清理状态，归档端口持有持久化文件操作；样本消息资料与节点/OCR证据共存，不能整体视为观测状态；
3. `OcrReviewStore` 持有独立的人工 OCR 复核批次、图片和复核状态，不属于正常 OCR 结果或 Incident 证据；其低上下文诊断回调是外部接线点；
4. active-run OCR 源帧/节点证据与 standalone OCR test 是两套独立生命周期，均由 `RunDiagnosticsManager` 负责准入和封存，但正常 OCR 识别结果仍由 OCR manager/engine 持有；
5. 本批确认了跨业务生产者、样本归档消费者和诊断消费者之间的共享状态，后续迁移必须拆分样本业务元数据、观测证据和人工复核资料。

R4-2 完成业务采集与 OCR/样本共享状态的核心闭合；R4-3 继续核实导出、恢复和跨进程 IPC 状态。

### R4-3 导出、恢复与跨进程状态

本批新增 `R4-S-014` 至 `R4-S-016`：

1. `RunIncidentAiExport` 持有的是从已封存运行派生出的导出状态，源证据仍由诊断/Incident 存储持有；导出输出有独立 manifest，不应回写或改变业务状态；
2. 样本归档恢复由 manifest、owner marker、完整性文件和目录状态共同决定；恢复、封存、导出和删除共享同一持久化归档契约，不能只删除观测文件而不修改恢复校验；
3. OCR 跨进程状态由宿主、Binder 服务、FD 解码器和 OCR engine 分层持有；AIDL detect/recognize、image FD、options、timeout 和服务发现属于业务 OCR 契约；requestId、write FD、wire relay 属于附加观测状态；
4. Binder 请求状态跨越宿主与插件进程，超时、unbind、FD close 和 relay 终止必须分别清理，不能把诊断 relay 的生命周期当作 OCR 识别结果生命周期；
5. 当前确认导出/恢复状态与业务样本资料存在文件协议耦合，跨进程 OCR 还存在外部发布版本兼容边界，后续 R5/R6 必须保留这些迁移约束。

R4-3 完成导出、恢复与跨进程状态的核心所有权闭合；R4-4 继续处理剩余 `UNRESOLVED_STATIC_OWNER`、混装状态和全量状态候选校验。

### R4-4 全量状态候选与所有权总校验

本批完成了状态台账的机器级总校验，但未把未具备源码语义证据的候选强行改成已确认：

- 状态台账总记录：4315；
- 已完成语义核实：26 条 R4 记录；
- 仍为 `UNRESOLVED_STATIC_OWNER`：4299 条；
- 仍标记 `UNKNOWN` 的生命周期、并发、业务消费者和观测消费者：4299 条；
- 机器校验：`PASS`，但该 PASS 只证明台账结构、行数和格式一致，不代表状态所有权语义已全量闭合。

因此 R4-4 的“剩余状态候选清零”尚未完成。当前真实结论为 `BLOCKED_BY_UNRESOLVED_STATE_OWNERSHIP`：已有 R4-1 至 R4-3 的核心状态所有权证据可以用于后续重点施工设计，但不能据此宣布 R4 全量完成，也不能把 4299 条结构候选视为可删除或观测状态。剩余候选必须按实际源码读写、生命周期和消费者继续语义核实，完成后再进行最终总校验。

### R4-4 OCR 状态候选语义补齐批次

本批新增 `R4-S-017` 至 `R4-S-020`，完成 OCR 高影响状态边界核实：

1. `OcrPluginSettingsStore` 持有跨进程插件启用配置，是业务插件选择状态，不是观测状态；
2. `OcrManager` 持有 Binder 连接、请求代次、active request、插件生命周期和结果发布状态，其中诊断 origin/listener 是可拆出的旁路；
3. OCR diagnostic channel 持有请求级证据关联和可选 write FD，失败不得改变正常 OCR 结果，但其 Bundle/FD 接线必须整体拆除；
4. OCR 超时、取消、重试、过期代理和 stale generation 属于正常 OCR 执行保护，不能随观测系统迁移删除；
5. 本批确认了同一文件内业务执行状态与观测旁路状态的混装边界。

状态台账累计 4319 条；机器校验仍为 `PASS`。R4 全量仍未闭合，剩余未决候选继续按源码语义核实，不以结构候选数量替代所有权结论。

### R4-4A 业务执行状态与观测状态分流

本批新增 `R4-S-021` 至 `R4-S-023`，完成三个高混装运行时的状态分流：

1. `AiReplyObservationRuntime` 的消息读取、草稿、发送、恢复和任务 lease 属于业务编排状态；故障记录、边界记录和诊断回调只是证据关联状态；
2. `MomoSocialAdapter` 同时持有私聊、收到的招呼、浏览的路由/身份/手势/恢复状态，以及页面观察、OCR、样本和 Incident 证据接线；只有后者属于观测迁移候选；
3. `GestureExecutionCoordinator` 持有 active stroke、FIFO 队列、取消、超时和终态投递，这些是业务动作安全状态；可拆的是 visualization/diagnostic callback，不是执行队列或页面代次校验；
4. 本批确认三个文件都不能整体迁移到观测目录，必须先拆出观测回调和证据字段，再保留业务执行状态。

R4-4A 完成业务执行状态与观测状态的核心分流；R4-4B 继续处理共享状态、持久化状态和外部状态，R4-4C 再进行所有权总校验。

### R4-4B 共享状态、持久化状态与外部状态

本批新增 `R4-S-024` 至 `R4-S-026`：

1. `MonitorStore` 的 boot recovery、停止撤权栅栏和运行授权属于业务安全持久化状态；UI display log projection 才是可替换的观测展示状态；
2. `MomoChatSessionSampleStore` 的 owner marker、run directory、manifest、ZIP 和清理顺序共同构成跨进程重启可恢复的归档状态；样本业务元数据与节点/OCR/runtime evidence 共用清理边界，必须先拆分再迁移；
3. `OcrPluginHost` 的 Binder、proxy generation、death recipient、call lease 和 reconnect 是正常 OCR 的外部业务基础设施；只有 requestId/write FD diagnostic relay 是可拆观测旁路；
4. 共享状态和持久化状态不能按文件夹位置判断归属，必须以创建者、恢复者、清理者和业务消费者为准；
5. 外部 OCR 状态跨越宿主进程和插件 APK，删除观测代码时必须保持 AIDL 业务字段、服务发现、FD 传输和连接安全语义。

R4-4B 完成共享、持久化与外部状态的核心分流；下一批 R4-4C 进行所有权总校验和剩余混装状态收敛。

### R4-4C 所有权总校验与未决候选收敛

本批完成全量台账一致性校验，并修正 R4 已确认记录统计：

- 状态记录总数：4325；
- 已完成源码语义核实：26 条 R4 记录；
- `UNRESOLVED_STATIC_OWNER`：4299 条；
- 生命周期仍为结构推断：4299 条；
- 业务消费者与观测消费者仍同时为 `UNKNOWN`：4299 条；
- 机器校验：`PASS`。

总校验确认：R4-1 至 R4-4B 的语义记录内部一致，已确认状态的所有者、读写者、生命周期和消费者字段完整；但剩余 4299 条候选没有源码语义证据，不能标记为业务状态、观测状态或可退役状态。

因此 R4-4C 的机器总校验已完成，未决候选的语义收敛尚未完成。R4 总体结论仍为 `BLOCKED_BY_UNRESOLVED_STATE_OWNERSHIP`。后续施工设计只能使用已确认的 26 条状态边界；任何“删文件夹 + 删调用点”的授权，仍必须排除未决候选并完成对应源码核实。

## 12. R5 补充进度

R5 已开始把候选问题回落到具体源码证据，新增 4 条语义核实记录：

1. `AiReplyObservationRuntime`：业务运行、恢复控制和观测回调混装；不能整体迁移；
2. `MomoSocialAdapter` / `MomoChatSessionSampleStore`：业务读取/发送/页面转场与故障证据、OCR源、节点归档混装；
3. `MonitorStore` 与 `RunDiagnosticsManager`：诊断 ready/begin/finish 结果参与运行启动/停止授权，属于已确认反向控制边界；
4. `NodeSelectorDiagnosticsBuffer`：招呼页面检查器写入、样本 store 清空/导出、诊断资源计量读取，构成跨组件共享状态边界。

本批没有把候选直接判定为可删除或可退役。R5 仍需继续核对重复实现、遗留旁路、动态入口和反向控制的剩余源码证据，最终形成可执行的迁移与退役清单。

追加核实了 3 条 R5 证据：

1. `OcrReviewStore` 与 `RunDiagnosticsManager` 都保存 OCR 相关资料，但前者是人工复核资料契约，后者是运行故障证据契约，属于并行但不等价的实现，不能合并删除；
2. OCR 插件 relay、Binder FD/pipe、wire 解码和宿主诊断入口构成跨进程旁路，当前确认其最终仍进入统一宿主诊断写入器，但迁移必须同步处理动态 IPC 契约；
3. `OcrReviewStore` 的诊断回调使用无 run/task/observation 上下文的普通 `recordLog`，不是绕过统一入口，但属于低上下文遗留入口，不能直接当作精确 OCR 证据。

R5 目前仍未达到全量闭合；以上记录是问题证据和迁移约束，不是退役授权。

### R5-1 混装职责与迁移边界确认

本批新增 `R5-K-009` 至 `R5-K-011`，将 R4 状态分流结果收敛为施工边界：

1. AI 回复、社交适配器和手势执行运行时不能整体迁移；业务草稿/发送/恢复、路由/身份/手势队列/终态状态必须留在业务核心，只有诊断输入、页面异常、截图、可视化和证据回调属于观测拆分候选；
2. 运行授权、停止撤权、启动恢复、样本 owner marker、manifest、ZIP 和清理顺序属于持久化/安全契约，不能随观测目录删除；UI 日志和节点/OCR/runtime evidence 可迁移，但必须先拆分文件协议；
3. OCR AIDL、image FD、options、timeout、Binder proxy/lease 和重连属于业务基础设施；requestId、write FD、wire relay 才是跨进程观测旁路，必须宿主、API、插件服务两端同步处理；
4. 本批没有授权删除任何对象，所有结论均是迁移边界和施工前置条件。

R5-1 完成核心混装职责和迁移边界确认。下一批 R5-2 处理重复实现、旁路和反向控制证据。

### R5-2 重复实现、旁路与反向控制证据

本批新增 `R5-K-012` 至 `R5-K-014`：

1. `RunIncidentEvidencePolicy` 与 `RunIncidentClassificationPolicy` 存在分类/准入判定的重叠使用，但当前结果仍服务于证据层和诊断投影，尚未发现直接控制私聊、发送或浏览执行器；
2. `NodeSelectorDiagnosticsBuffer` 是单一共享缓冲，不是可随意删除的重复副本；招呼检查器写入、样本归档排空、诊断管理器计量读取共同构成其生命周期；
3. `MonitorStore` 与 `RunDiagnosticsManager` 的 ready/begin/finish 属于已确认的运行生命周期反向控制；普通事件和 Incident 证据写入则是可降级的观测旁路，两者不能用同一种异常策略处理；
4. 当前确认的重复/旁路问题仍是施工约束，不是删除授权；只有完成调用点去重、替代端口和全仓反向校验后，才能把具体实现列入退役清单。

R5-2 完成重复实现、共享旁路与运行生命周期反向控制的核心证据收敛。下一批 R5-3 处理遗留退役对象与调用点清单。

### R5-3 遗留退役对象与调用点清单

本批新增 `R5-K-015` 至 `R5-K-016`，完成遗留入口和兼容格式的退役前置核实：

1. `OcrReviewStore` 的普通 `recordLog` 是低上下文人工复核故障入口，不能直接当作统一 Incident 证据删除；其人工复核批次和条目状态必须保留；
2. `recordLogForRun` 与 `latestReportText` 仍保持无生产调用的兼容入口结论，但删除前必须完成全仓引用、导出/恢复和辅助方法校验；
3. 诊断封存、Incident 导出和样本恢复仍读取旧事件、旧 capture、manifest/owner marker 等兼容格式；“新代码不再写入”不等于旧格式分支可删除；
4. 当前退役对象分为三类：无生产调用但待校验、低上下文仍有调用、历史格式仍有读取者；没有任何对象在本批获得直接删除授权。

R5-3 完成遗留对象与调用点的核心分类。下一批 R5-4 将把前 3 批结果映射为施工顺序、修改点和最终删除对象，并形成三张可施工清单。

### R5-4 施工映射与退役闭合校验

本批新增 `R5-K-017` 至 `R5-K-019`，将 R5 证据整理为三张施工清单的候选版：

#### 1. 业务专属迁移候选全集

仅包含可从业务文件中拆出的观测符号级对象：

- 诊断回调、结构化证据输入和页面异常记录；
- 截图注册与故障证据接线；
- 手势可视化旁路；
- OCR `requestId`、write FD、wire relay；
- 节点诊断记录的统一读写端口；
- 观测导出和 Incident 证据适配器。

不包含业务路由、发送/恢复、运行授权、归档业务元数据、手势队列、OCR AIDL 和 Binder 基础设施。

#### 2. 迁移时必须修改的外部耦合调用点

- `AppCompositionRoot` 构造注入、函数引用和截图注册；
- `MonitorStore` 的 ready/begin/finish 生命周期端口；
- `MainActivity` 独立 OCR 测试和导出接线；
- `MomoSocialAdapter` 页面异常、OCR、样本和诊断接线；
- `OcrManager`、`OcrPluginHost`、诊断 channel/relay/wire；
- 样本归档 manifest、恢复、导出和清理读取者；
- OCR 插件 Service、AIDL Bundle extra、FD pipe 和协议常量。

#### 3. 迁移完成后可进入退役校验的对象

- 无生产调用的 `latestReportText`、`recordLogForRun` 兼容入口；
- 仅服务于上述入口的私有辅助代码；
- 已完成替代后的低上下文诊断入口；
- 已完成历史资料迁移或保留期限确认后的旧格式读取分支；
- 已完成跨进程两端替换后的诊断 relay/wire 旁路。

本批没有把任何对象直接标记为可删除。退役闭合必须等待 R6 完成反向剥离证明：全仓源码、动态入口、Manifest、资源、生成物、IPC 和历史导出/恢复均无遗漏，且业务黄金闭环结果不变。

R5-4 完成施工映射和退役条件整理。R5 当前形成了可交给施工任务书的三张清单候选版，但 R5/R6 仍未取得删除授权。

### R6-1 正向剥离模拟

本批新增 `R6-K-004`，按迁移全集执行了只读正向引用模拟：

1. `RunDiagnosticsPort/RunDiagnosticsManager` 的生产调用、构造注入和函数引用仍有多处，不能只删除目录；
2. `NodeSelectorDiagnosticsBuffer` 存在招呼检查器、样本归档和资源计量三个消费者；
3. OCR 诊断 relay 存在宿主、API、插件服务、Bundle extra、FD pipe 和 wire 常量的跨进程耦合；
4. 运行授权、生命周期门禁、AIDL 业务字段、归档 manifest 和业务执行状态均被确认是保留依赖；
5. 当前未删除任何文件或调用点，仅完成假设删除对象的正向引用映射。

当前环境没有 `gradlew` wrapper，因此无法执行 Gradle 编译门禁。机器台账校验为 `PASS`，但不能把它等同于“剥离后编译通过”。R6-1 当前结论为 `BLOCKED_BY_BUILD_ENVIRONMENT`，待具备构建入口后补做实际编译和业务测试；随后进入 R6-2 反向残留排查。

### R6-2 反向残留排查

本批新增 `R6-K-005`。反向搜索覆盖源码、Manifest、AIDL、Bundle/FD 协议、归档完整性、导出管理器、历史 Incident 和相关测试引用，确认仍有以下残留耦合：

1. `RunDiagnosticsPort/RunDiagnosticsManager` 仍由 AppCompositionRoot、MonitorStore、MainActivity、Momo 适配器、OCR 和样本归档接线；
2. OCR 诊断 wire、Bundle extra、FD pipe、插件 Service 和 AIDL API 仍跨宿主/插件边界存在；
3. 样本归档完整性白名单、manifest、`runtime_logs`、`node_search`、`incident_history` 仍被恢复、导出和测试读取；
4. 外部 APK、生成产物和运行时动态入口不能仅由普通源码 `rg` 证明不存在。

R6-2 当前结论为 `BLOCKED_BY_REVERSE_RESIDUALS`：反向残留尚未闭合，仍不能执行最终删除。R6-3 需要在可用构建环境中完成最终闭合校验，包括生成物、动态入口、Manifest/IPC、归档恢复和业务黄金闭环。

### R6-3 最终闭合校验

本批新增 `R6-K-006`，完成当前环境可执行的最终总校验：

- 固定仓库：`ttiaogou/FRDM`，分支 `PP-DEV`，HEAD `fe0b957bb6e327a322b9a339850e4df17013be19`；
- 生产代码未修改，工作区仅有审计目录未提交变更；
- 机器审计和 `git diff --check` 均通过；
- 仍有 4299 条 `UNRESOLVED_STATIC_OWNER` 状态候选；
- 仍有 157 处 Manifest/AIDL/IPC/归档相关引用；
- 当前环境没有 `gradlew` 构建入口，无法执行剥离后的实际编译和测试；
- 外部 OCR APK、生成物和运行时动态入口无法通过本地静态检查完全证明无残留。

最终结论为 `R6_BLOCKED`，不是通过。当前成果已经形成施工前置边界和阻塞清单，但尚未达到“删文件夹 + 删调用点即可干净退出”的证明标准。进入施工前必须补齐构建环境、未决状态语义核实、动态/生成物/外部 IPC 校验，并由用户明确授权修改和删除。

### 构建验证记录

本次已检查并尝试启动本地构建：

- Gradle Wrapper：仓库不存在 `gradlew` / `gradlew.bat`；
- 系统 Gradle：未安装或不在 PATH；
- Java：存在 `/usr/bin/java`；
- Android SDK/ADB：当前环境未发现可用命令或 SDK 环境变量；
- 编译结果：未执行，原因是缺少 Gradle 构建入口；
- 测试结果：未执行；
- APK 产物：未生成；
- 生产代码：未修改；
- 审计机器校验：`PASS`；
- `git diff --check`：`PASS`。

该记录是环境阻塞记录，不是编译通过记录。补齐构建环境后必须重新记录编译、测试和 APK 产物的实际结果。

## 13. R6 补充进度

R6 已对当前已确认观测组件执行反向剥离检查，得到三项关键反证：

1. `RunIncidentHistoryStore`、`RunIncidentAiExport` 和 `RunDiagnosticsManager` 直接读取滚动事件、Incident 目录和封存文件，观测存储不是可直接删除的孤立目录；
2. OCR 插件侧通过服务进程、Bundle extra、FD pipe 和 wire 终止帧连接宿主，普通源码调用图不能单独证明 IPC 残留不存在；
3. `NodeSelectorDiagnosticsBuffer` 同时被招呼节点查询、运行资源统计和样本归档使用，删除任一侧都会改变状态生命周期或导出结果。

因此 R6 当前结论为 `BLOCKED_BY_PRECONDITIONS`，不是通过。原因是 R1、R3、R4、R5 仍存在未闭合对象、调用点和状态边界；在这些前置事实未闭合前，不能声称“剥离后剩余代码无遗漏”，也不能进入删除模拟或退役施工。

本阶段已完成已核实组件的反向证据登记，但尚未形成全仓 R6 完成结论。
