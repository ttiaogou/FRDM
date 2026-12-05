# PSC — 生产运行质量与长期稳定性专项施工任务

> 执行对象：Codex Cloud。本文为有限范围的施工指令，不是重新规划任务。逐阶段连续执行；每阶段独立完成核验、实现、验证、治理登记及原子提交。无阻断不询问用户。本文不授权改变既有业务契约、架构、安全保护或跨分支写入。

## 1. 任务定义与基线

- 仓库：`ttiaogou/FRDM`（`https://github.com/ttiaogou/FRDM.git`）；唯一授权分支：`PP-DEV`。
- 方案审计基线：`78631e9d41fa6d490a462d12bbfb6d9b8f26249c`（PDC-H finalize consolidation evidence），tree `fe609f158c5b9b34f3ea17c438918e68b61d8cc2`。
- 生产代码证据基线：`513c06812fa2fe1ca8be16211cd09b1a0669725e`（PDC-G）；PDC-H 相对该 SHA 仅修改 `docs/audits/AUDIT_CHECKPOINT.md`、`AUDIT_REGISTER.md`，无生产或测试差异。两基线的 Freedom CI 分别为 [47475884477](https://github.com/ttiaogou/FRDM/actions/runs/47475884477)、[47476815173](https://github.com/ttiaogou/FRDM/actions/runs/47476815173)，均为 SUCCESS。PDC-H 已完成职责收敛专项的工程结项，禁止重开该专项。现行真机与长时压力验证尚未完成。
- 背景：现有九个生产模块、434 份 Kotlin/Java 等生产源码。已完成全树盘点及重点生产调用链核验；未宣称已逐方法审完全部 434 份源码。本任务对下列固定对象进行分阶段专项复核，不要求再次全仓摸排。
- 目标：降低运行线程阻塞和历史数据读写放大；保证异常可分类、可恢复且不伪造成功；收敛异步生命周期和资源释放缺口；保护敏感数据及持久化事务；让真实故障留下可关联、可核验的现场证据。长期运行必须有可测量的资源趋势，而不是只证明 APK 可构建。
- 整体完成：PSC-A～H 各自有限施工项有实现并验证，或具备明确的保留/延期/阻断裁决与证据；所有适用工程门禁通过；设备证据与工程证据分别记录。不得以全仓零问题、代码行数减少、全部候选消灭作为默认结项标准。真正的业务或安全阻断不得以延期代替修复。

### 1.1 施工安全与基线变化

开始及每阶段提交前，确认 `git remote get-url origin` 指向目标仓库，`git branch --show-current` 为 `PP-DEV`，`git rev-parse HEAD` 与远端 `git ls-remote origin refs/heads/PP-DEV` 一致，`git status --porcelain` 无未授权修改（提交前仅允许本阶段预期 diff）。只允许读取授权分支及其历史 SHA，不切换、合并或写入其他分支。若云端检出 detached HEAD，先核验目标 ref 并建立明确的 PP-DEV 工作分支追踪关系；无法确认时停止，不创建替代目标分支。禁止 force push、重置他人提交和覆盖未授权文件。

若执行时 HEAD 前移：只读比较本文基线至新 HEAD 的实际差异；若仅无关文件变更，记录新 SHA，复用原证据。若影响本阶段锚点、契约或保护，仅核验受影响方法及直接调用者；目标行为仍相同则适配实现，不重复设计。若发现状态归属、架构、持久化契约、安全规则或授权冲突，暂停受影响项并记录冲突；不得猜测或覆盖。工作区污染、分支/仓库不符、无法建立可信基线、远端并发推进导致提交不安全，阻断写入及推进。

### 1.2 规范入口

已在 PDC-G 审计完整读取 `AGENTS.md`、`docs/agent/parts/00-架构冻结与强制约束.md` 及 01～15 分片；PDC-H 的 AGENTS.md blob 未变化。执行时按 AGENTS.md 要求实际读取当前版本，不复述全部条文。重点索引（目录均为 `docs/agent/parts/`）：

| 阶段 | 重点分片（00 全程必读） |
|---|---|
| A/B/C | 01 服务生命周期、02 入口与恢复、03 事件节点、09 输入、10 AI 去重、11 并发资源、12 数据通信、13 异常、14 观测、15 测试 |
| D/G | 01、02、03、04 手势结果、08 可视化、10、11、12、13、14、15 |
| E | 01、02、09、10、11、12、13、14、15 |
| F | 01、02、03、08、11、12、13、14、15 |
| H | 全部实际受影响分片（含 05/06/07 的既有动作约束） |

跨主题读取规则并集；05/06/07/08/09 等既有手势和输入保护即使无直接修改亦始终有效。另读 `docs/audits/ARCHITECTURE-GOVERNANCE-POLICY.md`、`BUSINESS-REGRESSION-PROTECTION-POLICY.md`、`RESPONSIBILITY_MAP.md`、`AUDIT_REGISTER.md`、`AUDIT_CHECKPOINT.md`、`AUDIT_CLOSED_INDEX.md`；业务验收参照 `BUSINESS-GOLDEN-CLOSURES-20261130.md`、`DEVICE-ACCEPTED-BEHAVIOR-20261129.md`。只更新实际证据变化的职责行与相关原编号，检查点滚动替换。本文不替代规范。

## 2. 已完成的决策、施工范围与共用契约

### 2.1 根因及证据等级

下列源码锚点均来自 PDC-G，PDC-H 生产内容相同。行号仅定位，不冻结实现。源码链接的统一前缀为 `https://github.com/ttiaogou/FRDM/blob/513c06812fa2fe1ca8be16211cd09b1a0669725e/`。后文给出完整相对路径别名。

| 编号 | 已核实的源码事实 | 裁决 |
|---|---|---|
| PSC-A1 | MonitorStore.setRunning L81–105 在同步锁中执行 commit，未检查结果；之后 beginRun/finishRun。RunSessionCommandUseCase.requestStart 返回成功依赖该调用。 | 修复运行授权事务结果及调用线程；不迁移权威状态。 |
| PSC-A2 | RunDiagnosticsManager.beginRun L303–355 在同步区创建目录、恢复历史、写 marker；MonitorStoreRepository.init 调用恢复。 | 耗时 I/O 脱离 UI/观察执行链，保留启动就绪及唯一诊断 owner。 |
| PSC-A3 | MomoSocialAdapter L4936/4962 在招呼列表观察中直接 recordNodeTree；MomoChatSampleNodeTreeStore.record L54–130 生成三种格式、差分并写临时文件与索引；MomoChatSessionSampleStore.recordNodeTree 为同步调用。 | 保留完整样本格式与唯一写入所有者，分离不可变快照与落盘，明确成功/受理语义。 |
| PSC-B1 | AiReplyDraftCoordinator L618–633、L714–766 在后台生成前读历史账本，并在协调器锁中 tryClaim；AppCompositionRoot 使用 HandlerTaskScheduler(mainHandler)。 | 调整既有后台执行及主线程续接边界，持久化成功之前不得开启模型/输入/发送。 |
| PSC-B2 | LocalReplyTaskRepository L26–98、L131–142 每次读取全量，加锁写入；LocalReplySegmentTaskRepository L19–49、L74 起全量读写；readReplyLedgerSnapshot L78–114 Files.readAllBytes，writeReplyLedgerSnapshot L118–142 全量加密原子替换。两账本无已核验安全淘汰期限。 | 消除事务内冗余读写，测量规模成本；不删除凭证，不改变持久化契约。永久容量解决需要独立授权（见 B）。 |
| PSC-C1 | RunDiagnosticsManager.recoverPreviousRunIfNeeded L1361–1385 将 marker 解析失败折叠为 false；writeMarker L2333 起 runCatching 无结果处理，并在 rename 失败时直接覆盖。 | 区分缺失、损坏、读取失败，保留原件，报告写入结果；非业务证据失败不得被伪装成功。 |
| PSC-D1 | HandlerTaskScheduler.schedule L9–12 忽略 Handler.postDelayed 返回值。TaskScheduler 契约返回可取消 ScheduledTask。 | 明确调度拒绝及恢复，不让未排队任务永久占用句柄。其他生命周期泄漏尚为候选，不预断定。 |
| PSC-E1 | MomoChatSessionSampleStore.persistChatBatch L450–498 保存标题、联系人本地标识、消息对象；OcrReviewStore 保存原图与裁剪。AI 配置已有加密、传输已有 HTTPS/禁重定向/响应限额。 | 采集数据、普通日志、显式导出区分信任域；保留既有有效安全机制，修复证实越界。 |
| PSC-F1 | RunDiagnosticsManager recentEvents 单 deque，L2416–2417 按 512 条淘汰；RunEventRollingStore 已分级预算；RunIncidentEvidenceStore 已具阶段/延迟/容量。 | 不建第二缓冲中心；检查关键证据在压力下保真，按实测决定是否在原 owner 内调整淘汰。 |
| PSC-G1 | ContactHistoryResolver.DraftHistoryPreload L38–88 单次消费、联系人变化清理，但槽本身无 visit/generation；GlobalNodeLayoutVisualizationUseCase L60–85 在无有效边界或 attach 失败时仍保留快照。 | 核验访问绑定及清理；前者如缺口成立在原槽内绑定；后者先区分允许独立层级查看与越界使用，不机械删除。 |

事实等级：A1/A2/A3/B1/B2/C1/D1 为源码确认的实现/结果语义或成本问题；E1/F1/G1 为已确认机制及待验证的风险，不宣称已发生隐私泄露、关键证据丢失、ANR 或跨 visit 串线。设备耗时、资源趋势、截图实景、OEM/Keystore/SAF/FD 实测均 NOT_RUN。不要用历史台账文字替代当前源码事实。

### 2.2 固定架构与职责裁决

1. 运行授权继续归现有 `RunStateRepository` 实现；`RunSessionCommandUseCase` 为用户命令边界；`RunSessionCoordinator` 管业务运行生命周期/代次/页面路由。持久化完成通知不取得页面或手势操作权。禁止引入第二运行状态中心或独立恢复器。
2. Repository 是持久化及加密事务 owner；`AiReplyDraftCoordinator` 仍拥有草稿/发送编排及准入，不持有第二份权威账本。保留 `ReplyTaskStatusTransitions`、`ReplySegmentTaskTransitions`、既有提交前凭证、原始任务身份、租约、收据、UNKNOWN 只读核验；不能将 I/O 迁移变成提前发消息。
3. 节点/窗口采集仍在原平台适配器，业务使用新鲜快照；只允许不可变、脱离平台对象的已采集数据跨线程。诊断/样本持久化继续由其现有 owner 执行。观测失败不改变业务决定，现有业务若明确要求样本保存成功，必须保持真实成功条件，不能以入队冒充完成。
4. `RunDiagnosticsManager`、`RunEventRollingStore`、`RunIncidentEvidenceStore`、`RunIncidentAiExport`、`SessionSampleArchiveManager` 保持原有入口与留存/冻结/投影/归档分工。禁止新建并行导出、采集、事件中心。诊断资源压力不得接管业务运行状态。
5. 生命周期修复优先在原资源 owner 内完成，沿用既有 scheduler、worker、回调代次、租约与恢复机制。允许在现有 owner 内注入测试用的执行器/时钟/故障接口及实现有界工作队列；禁止另建全局调度中心、改模块依赖、重构通用手势或页面识别。
6. 不修改 AGENTS.md、规则分片、默认业务配置、页面指纹、手势算法/坐标/节律/可视化约束、输入规则、发送确认、配额及私聊/招呼/浏览流程。PDC 退役和保留裁决继续有效。不得删除文件、旧协议、测试或有效断言，不新增常规测试文件；独立文件、构建依赖、存储格式/密钥迁移、跨进程协议、终态凭证淘汰策略、数据导出契约变更均需独立授权。本任务不要求这些变更。
7. 可在既有源码及端口内修复局部返回结果/异步衔接，并同步修改直接消费者和既有测试；不扩大公开契约或状态所有权。若必要调整触及冻结架构/契约，保留原保护并阻断该项，不能以临时兼容旁路完成。

### 2.3 路径别名及授权边界

为避免重复长路径，以下仅是本文路径简写；施工时展开为实际仓库路径。每阶段表格内明确列出的文件及其既有直接消费者/测试属于有限可改范围；直接消费者必须由实际调用关系证明，且修改仅为完成该阶段契约所必要。未列出的无关组件只读。每个阶段先在 diff 范围记录精确文件和方法，不新增文件、不借机全仓格式化。

- `A/` = `app/src/main/java/com/freedom/`；`B/` = `business/src/main/kotlin/com/freedom/`；`C/` = `core/src/main/kotlin/com/freedom/`。
- `AT/` = `app/src/test/java/com/freedom/`；`BT/` = `business/src/test/kotlin/com/freedom/`；`CT/` = `core/src/test/kotlin/com/freedom/`。
- `O/` = `ocr-plugin/src/main/java/com/freedom/ocr/plugin/`；`OT/` = `ocr-plugin/src/test/java/com/freedom/ocr/plugin/`。
- `M/` = `A/adapters/social/momo/`；`R/` = `B/features/aireply/`；`RA/` = `R/ai/`；`D/` = `A/data/`；`DB/` = `D/database/`。

## 3. 共用施工、验证、提交协议

### 3.1 工作方式

每阶段使用当前通过的父 SHA；先验证受影响的原有回归，复用该 SHA 已实际通过的同一用例/门禁证据（测试源码、生产依赖、执行条件无变化时无需重复运行）；证据缺失则运行。仅查本阶段对象的正反调用链及同类路径，至少覆盖私聊、招呼、浏览及共享生命周期相关分支。不得将 B～G 深度审计集中于 A。完成本阶段的原子变更后执行适用测试及完整架构硬门禁；出现失败定位生产根因，不降低断言、不排除测试、不改 CI 规则。代表性退化注入只在临时工作区/现有夹具中进行，验证失败后撤销注入、再验证正例；退化代码不得提交。

测试选择以仓库实际文件中声明的测试类为准（文件名不保证类名相同）；采用 `./gradlew` 对应模块任务及 `--tests '<实际全限定类名>'` 运行受影响类。不要虚构类/方法或新增平行测试。统一门禁：

```sh
python3 -m unittest discover -s tools/architecture -p 'test_*.py' -v
python3 tools/architecture/verify_boundaries.py --root . --show-advisories
./gradlew :business:test :core:test :app:testDebugUnitTest
./gradlew :app:assembleDebug :ocr-plugin:assembleDebug
git diff --check
```

上列 Gradle 命令为相应模块的验证入口；分阶段运行受影响模块/类，阶段完整全模块测试和双 APK 构建以 `.github/workflows/android-build.yml` 现行 Freedom CI 为准（包括 gesture、OCR 插件等工作流列出的适用任务）。不以本地部分任务冒充完整 CI，不重复执行已经由同一 SHA 的 CI 完整证明的工作。依赖下载/模型校验/签名失败不得绕过；CodeQL 或发布条件跳过标记 SKIPPED，不计为 PASS。

### 3.2 性能与资源的统一验收方法（不是新的生产配置）

以脱敏合成夹具、已有黄金闭环和现有观测资源计量为入口。对有修复的成本热点，以阶段父 SHA 为对照，在同一环境、相同数据量、同一操作序列、同一编译配置下测量：预热一次，至少三次独立运行，报告每次结果及中位数；记录数据规模、读取/写入/解密/序列化次数、耗时、队列峰值、可用内存/文件字节、拒绝与丢弃原因。对 JVM 合成夹具优先使用可重复的调用次数/状态断言，不把 wall-clock 浮动写入硬测试。耗时只作同环境比较，设备 P50/P95/P99 至少 100 个有意义样本再报告；不足则标记样本不足。禁止用 CI/JVM 耗时冒充 Android 主线程、native 内存、真实 OCR 或真机结果。

明确验收：已证实阻塞调用不得在主线程执行；事务内消除的重复读写次数须由测试证明减少且不新增 I/O；相同固定数据量循环后队列、活跃句柄和临时资源回到原基线（允许现有明确有界长期缓存）；所有既有配额及资源上限不被突破；新增拒绝必须有分类、不得伪造成功或发生业务越权。若耗时指标下降无实证，标记性能收益未证明；若出现可复现恶化，先定位并修复本阶段引入的退化。不得为达到任意速度数字改变业务节律或默认限制。

### 3.3 原子提交与治理

每阶段至多一个正式原子提交（包含该阶段直接相关生产、既有测试及治理记录）；无实际变化可沿用父 SHA，不制造空提交，检查点可随下一个实质阶段提交。先核查 `git diff --stat`、`git diff --name-status`、完整 diff 及 `git diff --check`；逐一核对权限/状态/安全门禁。向 `PP-DEV` 正常 fast-forward 推送后，用远端 SHA 重新读取所有变更文件，确认内容、UTF-8、完整性及差异正确。等待该 SHA 的适用 CI jobs 全部成功再推进；CI 失败修根因并按现行规则作同阶段最小修复提交（禁止改写历史，记录原提交、修复提交和失败原因；正常施工仍坚持一个原子提交，不为反复触发 CI 而拆分）。远端流水线不可用时停止下一阶段准入。

每阶段更新 `docs/audits/AUDIT_CHECKPOINT.md`（滚动替换，不留无限施工流水）及 `AUDIT_REGISTER.md` 的关联原编号；新增发现且确实无对应编号才使用本文 PSC 稳定项号登记。仅实际职责改变时更新 `RESPONSIBILITY_MAP.md`；只有具备规范要求的核销证据并满足长期价值时才更新 `AUDIT_CLOSED_INDEX.md`。已修复未真机验收继续 VERIFY_PENDING；候选有明确不成立/保留理由则 RETAINED；外部条件或独立授权不足则 DEFERRED；无法安全通过门禁则 BLOCKED。Git 历史保存详细证据，不新建平行审计台账。设备敏感原始证据不入仓库。

## 4. 分阶段执行指令

### PSC-A — 运行授权、诊断启动与样本 I/O

**前置**：基线核验及现行规则。关联 BP-007、AIOBS-002/012、PSC-A1～A3。阶段范围不包含回复账本实现（归 B）、marker 解析及原子写入细节（归 C）、观测留存策略（归 F）。

| 工作包 | 对象及允许范围 | 目标行为 |
|---|---|---|
| A1 | `D/MonitorStore.kt` setRunning/setBootRecoveryPending，`D/MonitorStoreRepository.kt`，`A/application/runtime/RunSessionCommandUseCase.kt` requestStart/requestStop，`A/application/ports/MonitorControlRepository.kt`，`C/core/runtime/RunStatePorts.kt`，`A/MainActivity.kt`、`A/app/AppCompositionRoot.kt`、`A/application/runtime/RunSessionCoordinator.kt` 的实际命令直连处 | 核验 start/stop 所有现行消费者与线程。同步 commit 必须检查结果；沿原命令边界将必要磁盘操作放入既有受控执行路径。开始请求仅在授权持久化成功且原就绪门禁满足后报告成功；失败不启动新任务。停止请求先保证原业务撤权/取消、不得继续派发，持久化失败必须可见且沿现有 owner 重检/恢复；不得显示已持久停止或允许旧授权静默恢复。SharedPreferences 内存值可能在 commit 返回 false 时已改变，不能仅回读内存布尔证明磁盘成功。保留授权与诊断生命周期独立，不让观测失败接管业务；不得简单改 apply() 代替耐久确认。若现行授权/撤权契约内无法安全处理持久化失败，阻断该项，禁止创造第二权威状态。 |
| A2 | `D/RunDiagnosticsManager.kt` beginRun/recoverPreviousRunIfNeeded 的调用线程，`D/MonitorStoreRepository.kt` init，`A/app/AppCompositionRoot.kt`，`A/MainActivity.kt` 现有启动准备工作 | 现有初始化、历史读取、目录扫描与封存准备从 UI/观察热路径移至既有后台 owner；通过不可变结果通知原调用者。保留防并发启动、active/finalizing 排除、上次未正常结束处理。禁止等待 writer 时持有显示日志锁，禁止 UI join/get 或以新的长等待代替同步 I/O。C 阶段处理 marker 细节。 |
| A3 | `M/MomoSocialAdapter.kt` recordNodeTree 直接调用处（4936/4962/6586 等），`M/MomoChatSessionSampleStore.kt` recordNodeTree/beginRun/finishRun，`M/MomoChatSampleNodeTreeStore.kt` record，直接归档消费者 `D/samples/MomoChatSampleArchiveDataStore.kt`、`A/ui/logs/SessionSampleArchiveManager.kt`（仅封存顺序必要联动） | 将 detached snapshot 的签名/差分/三格式生成及磁盘操作从观察调用栈分离，既有 sample store 管理串行、有界、按原 run 归属的落盘。队列受理和最终写入结果分开；失败/超限/取消记录可追溯状态；封存不等待主线程、不接收旧 run 迟到写入；保留 JSON/TXT/XML、节点预算、去重及原有完成证据门禁。若 `recordNodeTree` 的直接调用需要真实保存结果，返回/回调仅在实际成功后给出，不将布尔语义偷换为入队成功。 |

**核验**：只沿上述命令入口、服务恢复和样本三类直接路径，区分主线程与后台执行线程；证明失败时所有 UI 命令入口、恢复入口及关闭路径一致；对其他同步样本（`persistChatBatch`、`recordAccessibilityEvent` 等）核验是否同类，若其结果参与业务门禁，沿原事务保证成功确认，不扩大到新采集体系。无法安全搬移的独立路径登记 DEFERRED 或 BLOCKED，写明具体调用及原因。

**测试**：`AT/application/runtime/AppEntryAuthorityProtectionTest.kt`、`RunSessionLifecycleProtectionTest.kt`；`AT/adapters/accessibility/android/AndroidServiceLifecycleProtectionTest.kt`；`AT/data/RunDiagnosticsStabilityTest.kt`；`AT/adapters/social/momo/MomoReceivedGreetingsProtectionTest.kt`、`MomoPageObservationProtectionTest.kt`；现有 `test_entry_authorization.py`、`test_lifecycle_recovery.py`、`test_observability.py`。夹具注入持久化返回 false、写入/队列拒绝、停止后旧结果、封存竞争、诊断初始化失败；验证无假成功、无越权、无旧样本串入新 run，正常主闭环不退化。检测 I/O 线程及锁等待，提供前后调用次数/线程证据。

**完成/提交**：A1～A3 各有明确结果；涉及持久化安全的假成功必须修复或阻断阶段，不得放行。提交 `PSC-A isolate runtime and sample IO from observation paths`。适用全门禁和 CI 成功进入 B。

### PSC-B — 回复账本成本、持久化边界及增长治理

**前置**：A 完成。关联 BP-001/002/003/007、PSC-B1/B2。该阶段独占回复账本与 AI 持久化调用边界，C 不重复改账本结构。

**对象**：`DB/LocalReplyTaskRepository.kt` find/save/tryClaim/updateStatus/withFileLock/readRecords/writeRecords；`DB/LocalReplySegmentTaskRepository.kt` find/findByRequest/findByConversation/save/update/read/write；`DB/AndroidKeystoreConversationStoreCipher.kt` readReplyLedgerSnapshot/writeReplyLedgerSnapshot；`RA/ReplyTaskRepository.kt`、`RA/ReplySegmentTask.kt` 现有端口；`RA/AiReplyDraftCoordinator.kt` L618、675、723、755、1321、1930、2091、2357、2454、2773、2911、2935、3155 对应账本调用及实际完成/恢复消费者；`A/app/AppCompositionRoot.kt` 既有注入；`DB/LocalConversationRepository.kt` 的 pruneExpiredData/readStore/writeAtomically（只核验既有30天规则及成本，确证重复清理时修复）。

1. **线程与事务**：以 `AiReplyDraftCoordinator` 已有 backgroundExecutor 为优先执行边界，把主线程/协调器锁内的磁盘、文件锁、解密和全量写入迁出；不得在主线程等待 Future、文件锁或后台任务。按现有 request/visit/task/window/run generation 保存不可变事务身份，结果回主线程时重新复核原租约、页面、代次、状态。持久化认领或发送前状态提交未完成时仅允许只读观察；不得模型请求、输入、手势派发、确认计数提前。迟到已持久化结果由原 owner 按现有允许状态恢复/分类，不错误撤销已启动发送、不盲重放、不留下永久 REQUESTED 占用。现有安全顺序优先于性能。
2. **读写放大**：沿每种实际持久化事务核对相邻全量查询/更新。优先在现有 Repository 的同一锁定快照内复用解析结果，批量读取同一请求的相关记录；对可证明完全相同的幂等写入（尤其已 SENT 的精确重试）保持原返回语义并避免重写。禁止跨事务复用无失效证明的缓存；如需临时索引，仅存在于该次锁定快照内，不另持权威状态。保留文件锁/原子替换、AES-GCM 独立密钥域、严格解析、迁移及读回验证；不得将多个有独立持久化屏障的动作合并为一次事后写入。
3. **增长与容量裁决**：整任务状态含 SENT/COMPLETED/UNKNOWN，分段状态含 SENDING/SENT_UNCONFIRMED/UNKNOWN/SENT 等且凭证用于恢复、防重放；`cooldownUntilMillis` 并非已验证的安全删除时间。无安全历史淘汰证明，**本次不删除任何持久凭证、不截断旧账本、不增加任意 TTL、不更改文件格式、不增加新存储引擎**。当前 readAllBytes 没有账本自身字节准入证据；记录文件字节、记录数、读写/加解密成本（不含正文、标识），避免在观察热路径重复计算全量资源统计。检查现有是否有可复用的、语义适用于该账本的大小上限；只有真实已有合同才复用，超限需显式 storage failure 且保留原文件，不能当空账本。如果不存在安全上限，记录 DEFERRED：无损压缩/索引化、容量预算及安全淘汰期限需要独立存储契约授权；本阶段通过实际减少读写成本并隔离线程交付，不以新增无依据硬阈值导致正常业务永久拒绝作为解决方案。此延期意味着历史账本绝对有界目标尚未达成，最终必须明示。
4. **异常保护**：保留 `ReplyLedgerStorageException` 与状态转移表；不可读、加密失败、锁失败、更新失败不可视为不存在/发送成功。注入磁盘写失败、旧请求结果和重复提交；对失效事务不得修改新事务。既有30天会话历史保留规则不自动扩展至发送账本。

**验证**：`AT/data/database/ReplyLedgerPersistenceTest.kt`、`BT/features/aireply/ai/BusinessReplyLedgerProtectionTest.kt`、`AiReplyDecisionAndDraftProtectionTest.kt`、`BT/features/aireply/domain/contact/BusinessContactLedgerProtectionTest.kt`，私聊/招呼黄金测试；`test_ai_boundaries.py`、`test_responsibility_ownership.py`、`test_lifecycle_recovery.py`。在同一合成记录集（建议100/1000/10000条，均为测试数据而非生产限额）验证读取放大、重复查询、原子写失败前后、旧代次认领完成、UNKNOWN/不可变 SENT、复活后未发送/已发送区分。验证原有格式兼容及旧数据无损。用计数证明重复读写确实减少，不强制时间数字。对无法缩减的必需写入记录原因。

**完成/提交**：持久化阻塞和可避免的重复 I/O 有实际代码与断言；安全增长限制独立登记，不能误称无界账本已解决。提交 `PSC-B reduce reply ledger amplification and preserve durable send gates`。CI 成功进入 C。

### PSC-C — 异常传播、状态真实性与故障恢复

**前置**：B 完成。关联 PSC-C1、AIOBS-009、BP-007，使用 A/B 已完成结果，不重做线程或账本架构。对象：`D/RunDiagnosticsManager.kt` recoverPreviousRunIfNeeded/writeMarker/beginRun/finishRun 及直接调用者 `D/MonitorStoreRepository.kt`；`D/MonitorStore.kt` 其余 commit 返回值及直接消费（A 已解决的项仅查语义，不重复修改）；`D/ai/EncryptedAiModelConfigurationRepository.kt` load/save（已有严格失败语义，保留）；`DB/AndroidKeystoreConversationStoreCipher.kt`、`DB/LocalConversationRepository.kt`（只核验 B 未涉及异常边界）；`B/features/recovery/UnifiedRecoveryTransactionManager.kt`、`RA/AiReplyDraftCoordinator.kt` 的已有故障传播边界。禁止改变恢复状态机。

- 区分无历史 marker、合法非活动、损坏/格式无效、文件 I/O 失败、已恢复、恢复部分失败；复用现有诊断体系输出结构化原因及原 run 关联，不泄露原内容。异常原件不当不存在删除/覆盖；恢复旧 spool 的保全和安全路径检查保留。
- `writeMarker` 不再静默吞掉提交失败。采用既有同目录临时文件及安全原子替换能力；替换失败保留旧有效 marker 并明确失败，不直接截断覆盖旧文件。报告只在实际成功后标记 marker 已持久化；允许诊断降级但不可伪造正常封存、不可让失败阻断与其无关的正常业务。若平台不支持安全原子替换，沿既有异常分类保留旧证据，不降低原合同。
- 针对表中涉及的关键 I/O/异步回调边界，检查 `runCatching`、catch、布尔或 null 早退的消费语义；按现行枚举/类型区分暂态失败、确定失败、未知、取消、合法跳过/缺失，使用原恢复或隔离入口。只修影响正确性、证据真实性、安全性的实际分支，不机械替换无害 best-effort UI 清理。AI 配置已在解密失败时抛异常且保留密文、save 检查 commit，禁止改成默认配置或重复实现。
- 未决手势/发送必须保留只读核验，不能因异常恢复被当作未发生或重新生成；日志异常不改变既有业务结果。存储恢复失败只阻断依赖该权威数据的操作，其他合法业务按已有隔离规则继续。

**验证**：`AT/data/RunDiagnosticsStabilityTest.kt`、`ReplyLedgerPersistenceTest.kt`（位于 `AT/data/database/`）、`AT/application/runtime/RunSessionLifecycleProtectionTest.kt`、`BT/features/recovery/BusinessRecoveryProtectionTest.kt`、`BT/features/aireply/ai/BusinessReplyLedgerProtectionTest.kt`；`test_lifecycle_recovery.py`、`test_observability.py`、`test_ai_boundaries.py`。注入缺失/截断/非活动/损坏 marker、原子替换失败、历史 spool 部分失败、诊断写入异常、旧代次回调；断言状态与保留证据正确、无错误授权/重复发送。未发生的故障不伪造真实设备记录。

**完成/提交**：C1 根因消除；每项新发现归类并限定处理。提交 `PSC-C distinguish recovery and persistence failure outcomes`；CI 成功进入 D。

### PSC-D — 异步资源、取消和生命周期

**前置**：C 完成。关联 FULL-03/05/07、BP-004/009/010/011、R09G-G06、PSC-D1。只复核下列资源边界的创建、成功、超时、取消、异常、销毁、代次切换；已有修复保留，不复做。

| 对象（路径） | 具体目标与裁决 |
|---|---|
| `A/adapters/runtime/android/HandlerTaskScheduler.kt` schedule；`C/core/runtime/TaskScheduler.kt`；直接持有任务句柄的现有消费者（`C/core/runtime/PageObservationCoordinator.kt`、`R/ChatMessageReadCoordinator.kt`、`B/features/recovery/RecoveryScheduler.kt`、`B/features/accountbrowse/AccountBrowseScheduler.kt`、`A/adapters/accessibility/android/AndroidMonitorPreviewScheduler.kt` 等实际引用） | `postDelayed=false` 不再伪装已安排。保留接口及单次可取消语义，明确拒绝（可使用现有异常/结果语义），消费者在拒绝时不残留待执行句柄、恢复门闩或占用；沿已有合法重检唤醒/生命周期重新注册，不在失效 Looper 中自旋，不执行被拒绝的任务。若必须扩展公开端口契约则单独授权，不创建第二 scheduler。 |
| `R/ChatMessageReadCoordinator.kt`、`R/AiReplyObservationRuntime.kt`、`RA/AiReplyDraftCoordinator.kt`、`B/features/recovery/UnifiedRecoveryTransactionManager.kt`、`A/application/runtime/RunSessionCoordinator.kt`、`A/app/AppCompositionRoot.kt` | 现有 run/action/visit/lease 校验应先于共享句柄清除和状态更新；停止与服务销毁路径覆盖等待、运行和迟到回调；原 owner 清理，不跨任务取消合法新代。对既有 draft executor 核验实际生命周期（进程常驻可保留，服务级须销毁/取消）；不得每个任务创建线程池。 |
| `M/MomoChatMessageOcrProcessor.kt`、`A/ocr/OcrManager.kt`、`A/ocr/OcrPluginHost.kt`、`O/OcrPluginService.kt`；`A/adapters/accessibility/android/AndroidScreenshotCaptureCoordinator.kt` | 回调/超时单胜者、原请求身份、解绑、FD/Bitmap/hardwareBuffer/visibility lease 释放恰一次；超时后迟到资源释放而不提交结果，不误伤新 Binder 连接；原有签名及容量检查保留。实际 OCR native 内存、Binder 断开及设备权限变化须真机验证，不宣称已测。 |
| `A/MainActivity.kt`、`A/ui/logs/SessionSampleArchiveManager.kt`、`A/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt` | 检查已存在的 worker/线程、Activity 销毁/取消/失败及 browse 动作回调；只修证实的泄漏、迟到执行或无界队列。保留唯一导出事务、回读校验与删除保护；浏览必须完成 Back 确认才继续。 |

**验证**：`CT/core/runtime/RuntimeLifecycleProtectionTest.kt`、`AT/adapters/accessibility/android/AndroidServiceLifecycleProtectionTest.kt`、`AT/application/runtime/RunSessionLifecycleProtectionTest.kt`、`AT/ocr/OcrProtectionTest.kt`、`OT/runtime/OcrPluginRuntimeProtectionTest.kt`、`BT/features/aireply/BusinessMessageSessionProtectionTest.kt`、`AiReplyObservationRuntimeProtectionTest.kt`、`BT/features/recovery/BusinessRecoveryProtectionTest.kt`；实际受影响的 `gesture/gesture-runtime/src/test/kotlin/com/freedom/application/gesture/GestureRuntimeProtectionTest.kt`；`test_lifecycle_recovery.py`、`test_gesture_safety.py`。模拟调度拒绝、重复回调、超时后成功回调、停止/重启、取消/断开、Activity 销毁；每个资源验证恰一次释放、无旧代写入、合法新任务继续。重复运行固定闭环/取消循环，检查队列、句柄和临时资源回到有界基线；没有 Android 设备的 native 资源证明标 NOT_RUN。

**完成/提交**：D1 拒绝语义有保护；其余逐 owner 明确 FIXED/RETAINED/DEFERRED，禁止为清单全绿无证据改代码。提交 `PSC-D close async rejection cancellation and resource lifecycles`。CI 成功进入 E。

### PSC-E — 数据、通信、隐私与插件安全

**前置**：D 完成。关联 GOV-TEST-A08、AIOBS-010、BP-003/005/008/013。执行固定信任边界清单，不全面重构存储/模型协议。

| 范围 | 核验及施工裁决 |
|---|---|
| `M/MomoChatSessionSampleStore.kt` persistChatBatch、`M/MomoChatSampleDataMapper.kt`、`M/MomoChatSampleMetadataStore.kt`、`M/MomoChatSampleImageStore.kt`、`M/MomoChatSampleNodeTreeStore.kt`；`D/OcrReviewStore.kt` | 区分普通日志（脱敏结构化）、授权采集样本（必要正文/图像）、用户主动导出。确认所有落点属于既有 app-specific 数据目录及现有授权；普通日志禁止泄露正文、联系人原标识、API Key、模型自由错误正文。记录数据类别、访问者、保留策略、清理及泄露路径，不把用户授权采集的必要内容机械删去。对确证的错误路由/过量字段在现有写入 owner 修复；不改导出格式、不删历史样本。OCR Review 已有 256 MiB/8192节点限额，保留；检查超限及临时文件、失败写入，不能把拒绝当成功。 |
| `D/ai/EncryptedAiModelConfigurationRepository.kt`、`DB/AndroidKeystoreConversationStoreCipher.kt`、`DB/LocalConversationRepository.kt`、`DB/LocalReplyTaskRepository.kt`、`DB/LocalReplySegmentTaskRepository.kt` | 保留密钥域、AES-GCM、严格解析、原子替换和30天会话历史保留；核验密钥不存在/失效时不生成新密钥冒充旧数据可读，不泄露凭据；仅修实际发现的泄漏或读取边界缺陷。发送账本保留裁决见 B，不能重复设计。 |
| `A/adapters/ai/AiHttpTransportSupport.kt` execute/chatCompletionsEndpoint/readBounded、`RA/AiModelConfiguration.kt`、`RA/AiModelProvider.kt` 及现有直接网络/配置调用者 | 核验最终 URL 目标与配置一致、HTTPS、禁止重定向、无自定义信任绕过、请求和响应大小、连接与读取超时、异常正文脱敏。已有响应限额/连接关闭保留；对确证的非法 URL、无授权传输、无界数据路径在现有 owner 修复。可接受用户配置的合法 HTTPS 提供方，不擅自限制为固定厂商、不改变模型重试契约。若缺少安全请求尺寸政策且无法沿现行上限确定，登记限制并独立授权，不发明改变合法模型上下文的默认值。 |
| `app/src/main/AndroidManifest.xml`、`ocr-plugin/src/main/AndroidManifest.xml`、`A/ocr/OcrPluginHost.kt`、`O/OcrPluginService.kt`、现有两侧 AIDL | Manifest/AIDL 本次默认只读；检查现有签名权限、调用者验证、绑定/唤醒/回调归属、输入 FD/尺寸、包身份与签名一致，修复确证的实现层验证缺口。协议、权限声明、兼容资产及旧 APK 互操作若需改变，单独授权；禁止直接退役旧 Binder/AIDL。 |
| `D/RunIncidentAiExport.kt`、`A/ui/logs/SessionSampleArchiveManager.kt`、`A/MainActivity.kt` | 核验唯一导出入口、用户隐私提示、授权及范围、临时 ZIP 及清理；修复泄露、越权、错误删除或完整性缺陷，保留 manifest/回读/hash 验证；不改变已授权采集与导出契约。 |

**验证**：`AT/adapters/ai/AiTransportSecurityProtectionTest.kt`、`AT/data/database/ReplyLedgerPersistenceTest.kt`、`AT/ocr/OcrProtectionTest.kt`、`OT/runtime/OcrPluginRuntimeProtectionTest.kt`、`AT/data/RunDiagnosticsStabilityTest.kt`、`BT/features/aireply/ai/AiReplyDecisionAndDraftProtectionTest.kt`；现有 `test_ai_boundaries.py`、`test_observability.py`、`test_module_boundaries.py`。使用合成秘密哨兵测试普通日志/错误信息不泄漏、无授权目标不接收数据；验证非 HTTPS、重定向、容量超限、错签名、失效密钥、导出写失败及无回读不得清理。已有 A08 归属无独立测试文件，不新增空壳；在现有归属文件补独立失败边界，若确实无法承载则独立授权。真实设备签名轮换、Keystore、SAF、跨 APK 互操作与文件系统保护 NOT_RUN 时保留。

**完成/提交**：每条信任边界有源码证据、明确处置及必要反例；不存在已确认未处理的当前授权范围内可利用安全缺陷。提交 `PSC-E enforce existing data and communication trust boundaries`；CI 成功进入 F。

### PSC-F — 观测性能、现场取证与综合资源预算

**前置**：E 完成。关联 AIOBS-001～012、AIOBS-SCREENSHOT-COVERAGE、AIOBS-013、OBS-CLOSURE-001/002/003。A 已处理样本 I/O，D 已处理资源释放，E 已处理隐私；本阶段不重复这些实现。

**对象**：`C/core/runtime/PageObservationCoordinator.kt`、`R/MomoPageObservationCoordinator.kt`、`A/adapters/accessibility/android/AndroidMonitorPreviewScheduler.kt`、`A/adapters/accessibility/android/AndroidAccessibilityGateway.kt`（观察采集路径）；`D/RunDiagnosticsManager.kt`、`D/RunEventRollingStore.kt`、`D/RunIncidentEvidenceStore.kt`、`D/RunIncidentAiExport.kt`、`C/core/logging/RunLogBudgetPolicy.kt`、`A/app/AppCompositionRoot.kt` 现有截图接线；`M/MomoChatSessionSampleStore.kt`、`D/OcrReviewStore.kt`、`A/ui/logs/SessionSampleArchiveManager.kt`（仅资源计量/既有留存预算）。

1. **观察与成本**：用现有脱敏观测事件或既有计量记录相同窗口代次、观察目的及实际 snapshot 获取次数，比较业务和监控通道是否发生无新增价值的重复读取。只有同一不可变快照、同包/窗口/代次/证据时点、目的及文本范围兼容时才复用；不将旧快照用于操作授权或取代必须的新鲜读取。没有证明重复时 RETAINED，禁止建立通用快照缓存中心。
2. **关键事件保真**：现有 rolling store 独立 lane、incident 冻结、512条 recent ring、writer 队列与 screenshot worker 已存在。先用固定压力夹具验证关键事件在高频正常记录、writer 满、封存时的实际保留与拒绝原因；仅当缺口成立，在 `RunDiagnosticsManager` 原 owner 的现有缓存/队列策略内保障原关键事件优先（复用已有 lane/priority 定义），不得创建平行 ring、无限增容或放宽默认预算。对相同原因/同事务的故障聚合保留首次、最近与代表性证据，独立事务不得错误合并。每个主任务正常完整闭环只保留最近一个及当前必要过程，复用已有权威闭环边界，不凭时间/日志文本推断业务完成。未完整落盘或存在未决异常不能覆盖旧有效正常证据。
3. **故障现场**：逐一沿现有结构化生产者核验页面故障的 run/task/trace/action/page/generation/observation/capture/parent 与触发序号关联。固定故障类别：私聊读取/身份采集失败、招呼进入/返回失败、浏览详情/翻页/Back 失败、手势拒绝/未知结果、OCR 超时/结果失效、窗口/服务切换、持久化与资源压力。页面相关故障复用已有 anomaly trigger/incident 及 capture provider；确保每个已确认触发有匹配的截图、节点树和必要上下文，或明确 `unavailable`/超限/迟到/平台不可用原因。保留 PRE/POST 等现有证据阶段、captureDelayMs、原 run 和窗口；禁止以错误窗口、后续页面或过期截图冒充故障现场。非页面故障只记录必要上下文，不强行采图。恢复过程关联原触发及实际业务续接；不将返回/恢复准入等同业务完成。已有取证门禁、单截图 worker、有限等待及容量均保留。
4. **预算**：沿现有 `RunLogBudgetPolicy`、各存储 owner 记录实际目录、各自现行字节/记录限额、活跃/封存/临时文件、异常保留与清理状态，按根目录去重计算总量，区分文件逻辑字节与实际磁盘占用。预算内正常记录不得随次数无限详细累积，验证现行历史淘汰及保留优先级；故障/未导出证据按原策略保留，不能为总容量数字删除有效凭证。对有明确原规则的超限处置缺口修复；缺少跨根总预算的独立授权时不新增任意总限额或跨 owner 删除器，记录 DEFERRED 及各 owner 当前合计上界是否可证。F 不替代 B 的账本容量任务。
5. **唯一导出**：核验真实触发、截图/节点状态、恢复及计数经既有 AI evidence 导出引用；失败或缺失必须体现在 manifest/关联状态，不因 ZIP 存在宣称证据完整。沿唯一综合导出入口，无旁路。

**验证**：`AT/data/RunDiagnosticsStabilityTest.kt`、`AT/adapters/accessibility/android/AndroidPageObservationProtectionTest.kt`、`AT/application/monitor/AppMonitorObservationProtectionTest.kt`、`CT/core/logging/DiagnosticPolicyProtectionTest.kt`、三黄金闭环现有入口、`test_observability.py`、`test_page_observation.py`。压力夹具模拟正常高频、队列满、跨窗口迟到截图、截图/节点缺失、封存迟到、错误关联、重复故障及独立事务、ZIP 缺失引用；验证关键保真和明确缺失分类、正常闭环替换及原预算。测量 caller 开销和 snapshot 获取次数；仅记录实测。真机需核验实际故障截图与节点树一致及可供 AI 复盘，云端不能以模拟 PNG 代替。

**完成/提交**：每种固定故障类别有现有生产者锚点及正/负证据，或明确无可达生产触发/缺失原因；证据完整性和开销可验证，真机/综合容量限制如实登记。提交 `PSC-F protect incident evidence and measure observation costs`。CI 成功进入 G。

### PSC-G — 缓存新鲜度及访问隔离

**前置**：F 完成。关联 R09G-G06、D01-013、AIOBS-011、PSC-G1。只查现有缓存及直接消费者，不新增缓存框架。

- `B/features/conversation/domain/contact/ContactHistoryResolver.kt` DraftHistoryPreload.prepare/consume/clear；`R/AiReplyObservationRuntime.kt`、`RA/AiReplyDraftCoordinator.kt` 或其他实际引用处：通过引用搜索确定每次 prepare、consume、clear 的真实调用者，特别是同一联系人跨 visit、OCR 迟到、私聊/招呼切换、停止/恢复。若现有调用者已完整保证同一 visit/generation，保持实现并补现有独立反例证明；若存在缺口，在原 preload owner 的不可变槽内绑定原 visit/generation/已验证联系人及必要窗口/任务标识，消费时一致性检查，失配丢弃后按原流程重新查询。不得以昵称绑定、缓存跨 run 或改变历史查询时序、安全准入。没有新的全局缓存/第二历史 Repository。
- `A/application/monitor/GlobalNodeLayoutVisualizationUseCase.kt` show/snapshots/clear，实际 `NodeBoundsHighlightOverlay`、`NodeHierarchyOverlay`、`NodeLayoutSnapshotExporter` 消费者：确认失败后保留 detached snapshot 是否为独立层级查看所需。若保留仅服务同一有效目标的只读层级查看，明确其有效上下文并验证切换目标/清除/销毁时失效；若导致过期或错误目标展示/导出，在原 owner 清理或校验。不得将只读快照升级为 UI 操作授权，不删除有效层级入口、不改变导出格式。
- 观察/模型/OCR 其他缓存仅沿上述调用链和已识别同类路径复核。对于无证据重复的缓存保留；D 的迟到资源和 B 的账本不重复治理。

**验证**：`BT/features/aireply/BusinessMessageSessionProtectionTest.kt`、`AiReplyObservationRuntimeProtectionTest.kt`、`BT/features/aireply/ai/BusinessOcrContextProtectionTest.kt`、`AT/application/monitor/AppMonitorObservationProtectionTest.kt`、`AT/adapters/social/momo/MomoPageObservationProtectionTest.kt`、`CT/core/accessibility/inspector/NodeInspectionProtectionTest.kt`；`test_page_observation.py`、`test_lifecycle_recovery.py`、`test_responsibility_ownership.py`。注入同联系人跨 visit、旧代 OCR、切换目标/attach 失败/零边界/清除后的读取与导出，确认不串线、不错误删除合法只读层级。正常同 visit 仍可单次消费而不重复查询。

**完成/提交**：两项候选有证据裁决；缺口成立则修复，不成立则保留。提交 `PSC-G verify cache freshness across visits and windows`（无代码变化可在 H 登记而不造空提交）。CI 成功进入 H。

### PSC-H — 综合工程验收、长时实测与结项

**前置**：A～G 每阶段适用 CI 成功；已确认安全阻断均解决。仅验收累积净差异、实际生产调用链及本专项保护。不再启动新一轮全仓治理。

1. 固定最终生产 SHA，记录从本文初始基线至最终生产 HEAD 的净差异、文件清单、阶段父链、各阶段 CI、测试/退化证据及遗留事项。核验没有非授权文件、新架构层、默认参数、持久化格式、协议、安全断言变更。复用已有 CI 证据，同 SHA 已通过的完整任务不重跑；如最后有实际生产修复，重新执行受影响测试和完整门禁。
2. 三黄金主入口使用实际生产逻辑：`BT/features/aireply/PrivateMessagesGoldenClosureTest.kt`（读取→回复/适用媒体→确认→唯一计数→返回确认→继续）；`BT/features/aireply/ReceivedGreetingsGoldenClosureTest.kt`（交接→读取→回复→确认→计数→安全返回→交还私聊；合法无发送终态不生成配额凭证）；`BT/features/accountbrowse/BrowseGoldenClosureTest.kt`（读取→详情/图片翻页→确认→Back→列表确认→继续）。重点验证既有负向保护：未确认不计数、重复收据不重复计数、错任务/窗口/代次拒绝、暂态可恢复、未知发送不重放、返回失败不推进、持久化失败不冒充成功、取证失败不越权。保留已验收的手势及 OCR 行为。
3. 云端可执行的合成压力验证：沿既有测试文件复用固定夹具，以至少100轮重复闭环或重复资源创建/取消（按实际对象选择）验证计数/队列/文件/资源不无界增长，账本以 B 的不同固定规模比较；循环是合成测试，不表示实际设备长时运行。确认无持续增长的临时文件、在途句柄、队列或正常详细记录；账本历史绝对有界若缺授权保持 DEFERRED，不冒充完成。
4. 真机验收清单：使用同一最终 SHA 的配套主 APK/OCR APK、相同设备/Android版本/配置和可控测试账号，记录 5m/1h/5h/24h 各阶段（连续观测可在一次长时运行中取点）；每点采集 Java/native/总内存、线程数、在途任务/队列、账本/观测/样本/临时资源字节、OCR耗时、主线程及业务阶段耗时分布、正常完成数、失败/恢复/重复计数、有效故障截图与节点树及缺失原因。至少记录基线/最终两次同条件对照；正常业务继续，不改变节律，不使用真实敏感消息作仓库证据。停止/重启后观察资源释放与历史恢复，验证私聊/招呼/浏览实际行为。实测必要截图、节点树、SAF 回读、Android Keystore/FD、绑定与重连。如云端无设备/无安装权限，不尝试绕过系统，标记 NOT_RUN 并提供明确设备复验清单与 SHA；不声称“长期越来越慢”问题完全解决。
5. 交付判定：工程结项=已授权有限修复和候选裁决完成、实际适用全门禁和 CI 通过、尚未完成设备/存储政策独立事项明确登记。正式 APK 交付/生产稳定性全面验收须满足 AGENTS 第15分片和业务回归规范的全部必要真机、签名、上传等要求；不把工程结项当成正式发布批准。未授权存储格式/容量策略、真实长期设备证据等独立限制可延期，但不抹除风险。

**提交**：仅更新实际需要的现有治理文档（检查点滚动替换、关联台账及必要职责/核销行），提交 `PSC-H finalize runtime quality evidence and acceptance limits`。如无文件变化，不制造空提交。最终文档提交 CI 也须核验，报告最终 HEAD 和生产验收 SHA，区分两者。禁止以 H 顺手修改与本专项无关代码；如发现 A～G 引入的阻断性退化，回到相应 owner 进行最小修复并重新验证后结项。

## 5. 中断、失败及续接规则

- 正常中断：依据 `AUDIT_CHECKPOINT.md`、Git 父链及实际 CI 状态恢复最后未完成阶段；检查点记录阶段、父 SHA/提交 SHA、已完成工作包、实际测试结果、未完成事项、阻塞、下一步。已通过且证据仍有效的阶段不重开；未提交的工作区先识别和保护，不覆盖他人修改。不要为阶段性总结而停止合法连续施工。
- 可直接修复：本阶段已授权 owner 内、证据明确且保持原合同的问题；例如已确认结果被吞、资源未释放、重复 I/O、迟到回调缺门禁。修复同时进入已有归属测试，不放宽断言。
- 可保留/延期：没有独立缺陷证据的相似实现、仍有兼容价值的接口、需要真机的性能/平台候选、缺乏安全淘汰合同的持久账本、跨目录总预算独立政策、未经授权的协议/架构迁移。记录源码依据、影响、独立下一步及解除条件；不影响不依赖该项的其他合法施工。
- 必须停止受影响项：现有架构无法承载目标且需要新增 owner，需改变持久化格式/默认配置/协议/既有业务规则，必须删除有效证据、测试或文件才能推进，或关键证据与原契约冲突。保持原实现和保护，不用替代路径绕过。若该项属于本阶段必要安全目标且无法隔离，阻断阶段；否则标明独立延期并继续其他项。
- 阶段阻断：分支/仓库/HEAD 无法确认、工作区或远端冲突、适用门禁失败或未执行、修复引入越权/丢数据/重复发送/假成功、必需调用链或证据无法核验、CI 失败。不得把 BLOCKED 改成 RETAINED 假结项；禁止在未通过的生产提交上继续叠加下一阶段。必要时请求独立授权并提供冲突位置、原合同、影响和可选方案，不要求用户逐步确认正常施工。
- 真机缺失是设备验收阻断，不自动等于云端工程施工阻断；当规范要求特定设备行为证据才能正式交付时，不交付正式 APK。真实环境依赖失败（如模型下载/签名/CI）单列，不伪造结果。

## 6. 最终交付格式（Codex 执行完成后）

提交报告至少包括：目标仓库与分支、初始/最终生产/最终文档 SHA；各阶段实际变更文件、修改原因、原子提交与 CI 链接；新增/删除文件数（本任务应为0）；每条 PSC/原台账项的证据、处理结果、剩余限制；实际测试、退化注入、性能及资源指标、设备证据分层；明确 PASS / FAIL / NOT_RUN / SKIPPED / VERIFY_PENDING / DEFERRED / BLOCKED；正式 APK 是否具备交付条件及未满足项。不得伪造测量、设备结果、CI 或提交。附仍需独立授权事项的有限清单，不另起施工任务或无限扩张范围。

## 7. 方案生成质量核验及已知限制（给执行者）

- 仓库、分支、PDC-H HEAD、PDC-G 生产基线与对应 CI 已核验；路径、关键方法、状态枚举、治理编号和上述测试文件均来自实际目标分支文件树及关键源码。测试类名由执行时从文件声明取用，避免虚构测试方法。
- 已确认缺陷有明确目标行为和 owner；候选仅在有限专项内取得证据后修复或保留。未完成的逐方法全仓审计不转化为本任务的全仓重审要求。阶段独立，重复治理禁止，已有证据直接复用。
- 明确保留原架构、状态权威、数据格式、安全、动作和业务契约；不授权退役资产、迁移存储或任意淘汰凭证。B 的永久增长解决、F 的跨根总容量政策及 E 的潜在协议/权限合同变更如确有必要，属于独立授权事项，不能声称本专项已将全部资源绝对有界化。
- 规划者只读审计，未修改生产代码、未运行本次 PSC 测试或真机压力；历史 CI 仅证明其对应旧 SHA。本文件不包含任何未交付的隐含要求。建议存放 `docs/tasks/active/FRDM-PSC-production-runtime-quality.md`，但本次方案生成不写入仓库。
