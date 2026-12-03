# AUDIT_CHECKPOINT — PP 当前治理检查点

仅记录当前进度，不替代 [AGENTS.md](../../AGENTS.md)，不授权下一阶段改动。历史见 Git 提交及原审计报告。reviewedHead/tree 为本轮实际复核的施工前基线，最近完整 CI 已通过的提交另见已验收工程基线；本次结项记录提交的 SHA 和 CI 以 Git/Actions 实际记录为准，避免自引用及无意义反复提交。

## 故障根因审计第四阶段 4H：旧执行路径与公共职责复查（2026-12-02）

- 仓库 ttiaogou/FRDM，唯一授权分支 PP；reviewedHead `8aab5a1f2683fd527510c5e866e113d022fa410a`，reviewedTree `b3e7c10112342c8965739275c24d0ef38161a4e5`。通过 GitHub 接口施工，无本地工作区。4G Freedom CI [46951030952](https://github.com/ttiaogou/FRDM/actions/runs/46951030952) 自动 push，最终 success；架构日志 173 tests OK，动作日志 GESTURE_BEHAVIOR_PASSED（6 项）、BUSINESS_CAPABILITY_EVIDENCE_PASSED（12 份当前报告、13 能力组）；Freedom/OCR APK 构建与发布 success，CodeQL skipped。此为被审查生产基线的 CI，不是本次文档提交的 CI。
- 第四阶段累计比较起点 `5eec0c3d858f3911c5fccaa24a1a684f1483a1e1` 至 reviewedHead：9 个提交（4A f38ec862、4B 92f13446、4C b0a340ac、4D cb584b9b / 修复 2eebe431、4E 86c111c6、4F 9f4be3c9 / 修复 8c65367d、4G 8aab5a1f），31 个修改路径（26 生产、5 测试），无增删文件；原有架构检测、CI 配置不在差异中。
- OWN-25/26/27、OWN-07：4A 的 ActionDispatchFact 及 GestureSubmission/GestureExecutionStatus 映射仍在生产调用；运行时入队接受、平台尝试、完成与 UNKNOWN 分离。4B 的 NavigationTransactionPolicy.submitBack/requiresDestinationVerification 被 MomoSocialAdapter、AiReplyObservationRuntime、AndroidAccountBrowseWorkflow 使用；receipt.accepted 可用于事实/日志，不等于业务到达证明。旧 enum 分支仍有调用，不能仅凭枚举比较认定为旁路或删除候选；第五阶段逐一检查 UNKNOWN 后是否等待独立目标证据。
- OWN-13：4C 的 MomoInboxIdentityCaptureState.ProfileCapture 持有独立私聊/招呼实例；MomoSocialAdapter 共用 reserveProfileScroll、settleProfileScroll、retireProfileScroll、recordProfileBackSubmission 和身份解析；保留 visit/源任务/窗口与原返回验证。尚未证明全部暂态失败缓存及旧回调缺陷已经消除；不关闭 R09G-G06。
- OWN-14/16/18/24：4D 的 AiReplyPageEvidence 提供 collectChatWindowEvidence、verifyChatWindowEvidence 等公共证据；ReceivedGreetingsChatEvidence 中三条原门禁入口仍是薄委托，独立屏幕外定位器检查保留，不视为第二状态所有者。4E 的 ChatMessageReadEvidence.outgoingSendEvidenceKeys/sendMessageEvidenceKey、AiReplyDraftCoordinator.refreshPreSendOutgoingBaseline 及 ReplySegmentTaskStatus.requiresReadOnlySendVerification 已接入，原收据、媒体、持久化和发送准入保持独立。真正窗口重建后正向续接、消息和 OCR 结果新鲜度仍待验证（FULL-03、AIOBS-013）。
- OWN-06/08/09/10/12：4F 普通招呼返回与挂起私聊检查点 re-arm 共用 isConfirmedPrivateInboxRoute / hasPendingGreetingsReturnIntent；verifyGreetingsToPrivateHandoff、tryRearmSuspendedPrivateRecovery 明示源租约，正常续接与异常恢复分别保有原检查点和门禁。仍有 schedulePairedContinuation 调用 recoverRetryablePrivateList("PRIVATE_RESUME_AFTER_GREETINGS")、observePairWake 调用同一方法的 PRIVATE_RESUME_AFTER_PAIR_IDLE；这些确实进入恢复链路，但尚无本轮真机证据判定为误触发或证明招呼二轮回顶根因。保留契约，归第五阶段沿实际状态与检查点证据审计（REC-ISOLATION-001）。
- OWN-30/31/32：4G RunDiagnosticsManager 两个查询复用 matchesRecentPageTrigger，OCR 来源树管理器和 writer 共用 RunIncidentEvidencePolicy.isValidOcrSourceTree，writer 额外拒绝负窗口 ID；RunIncidentEvidenceStore 继续独立验证 trigger sequence、窗口、代次、时序；AppCompositionRoot 仍注册现有截图提供者及统一观察的 captureAnomalyPage，未另建导出入口。候选允许缺 activity 与最终证据严格匹配不同，不合并。单 worker 忙、超时、窗口失效、容量拒绝仍可能导致现场缺失；OCR LAST_KNOWN 不得冒充故障现场（OBS-CLOSURE-001、AIOBS-013、BP-011/013）。
- 本次 4H 仅记录复查检查点，不修改生产、测试、配置、规范或既有历史记录；无可直接删除旧生产路径的充分证据。核对累计差异及上述关键入口/调用者，未穷尽全仓动态调用图、全部状态读写、Android 真机和故障 ZIP。阶段四已完成已授权范围收敛与复查；缺陷候选仍 VERIFY_PENDING，不将 CI 通过等同于故障根因清除或真机验收。下一阶段在既有唯一公共实现中结合真实故障证据集中修复，按三条黄金闭环验证，禁止将本记录作为扩展架构或删减门禁授权。

## 底层保护第六阶段：最终验收与工程收口（2026-12-01）

- reviewedHead: `32e726fbc99566b9f9b8feb0dc5c9001cf669fc1`；reviewedTree: `e023288290eb03696515e7127e25d8a9e7268846`；仓库 ttiaogou/FRDM，分支 PP。实际完整 Freedom CI [46740518728](https://github.com/ttiaogou/FRDM/actions/runs/46740518728) success，源码导出 46740518712 success。六个 job（架构、动作/业务、两个 APK、CodeQL、发布）均 success；两 APK 签名检查与 verified APK artifact 上传通过，不代表不同批次 debug 签名一致或正式设备验收。
- 实际读取本轮 Gradle-test-reports artifact 15538970709 ZIP，SHA-256 `98f18735668dcc5cda704e9c901584ab4a8d02331a59bdcc94a9de0e9d381b25`。11 份 JUnit XML 共32项，失败0、错误0、跳过0；三条黄金闭环各1，身份/私聊子事务恢复各3，手势6，ReplyLedgerPersistenceTest 7，OcrProtectionTest 5，RunDiagnosticsStabilityTest 5。日志实际执行 :app:testDebugUnitTest、:business:test、:gesture-core:test（非 FROM-CACHE），OCR plugin:testDebugUnitTest NO-SOURCE。现有结果门禁输出 GESTURE_BEHAVIOR_PASSED（6项）及 BUSINESS_CAPABILITY_EVIDENCE_PASSED（11份报告、13能力组）。架构组 171 项通过；未将 JVM 夹具等同于设备端到端。
- 自规范正式接入 `7ccccc0e5030e842c2043cdaea8718050a9563eb` 起至 reviewedHead：7个提交，30个路径变化，3个新增独立组件测试文件，无删除。实际比较28个受保护路径（含14分片、现行/原始归档、AGENTS、完整性清单、三黄金入口、原主要架构/业务检测、workflow），blob 全部相同。现行源码434份；12份 Kotlin 测试及辅助源（11测试类+1辅助）、55份 Python 架构测试文件。统计不等于逐方法穷尽审计。R11 仅增断言，原有门禁未取消。

### 14份规范复核矩阵

| 分片 | 原职责/实现 | 本次验收结论 |
| --- | --- | --- |
| 01 | 服务、订阅、运行授权、生命周期日志 | 已有保护及架构门禁；Android 重连/冷启动与授权持久化待验 |
| 02 | PageObservationCoordinator / RunSessionCoordinator / TaskCoordinator / UiWriteAuthorization | 唯一观察/租约/写入权、代次和恢复；三黄金自动回归通过，真机待验 |
| 03 | AndroidAccessibilityEventPipeline / AndroidNodeSnapshotReader | 有界检索、事件过滤和刷新；架构/业务门禁通过，设备覆盖未穷尽 |
| 04 | GestureExecutionCoordinator / AndroidGestureDispatcher | 唯一动作与结果闭环；架构及动作回归通过，Android 平台回调待验 |
| 05 | 手势安全区域 | 现有几何行为门禁通过，不改算法 |
| 06 | 手势轨迹/滑动 | 现有动态及滑动行为门禁通过，不改算法 |
| 07 | 时间策略 | 原参数与行为保留；未单独完成所有时序分布真机测量 |
| 08 | 现有手势可视化 | 现有安全边界保留，设备权限/旋转/覆盖层异常待验 |
| 09 | 输入和发送安全 | 原分段、最终写入及确认保护保留；黄金/恢复测试通过，设备待验 |
| 10 | AI 回复及仓储去重 | 三黄金及独立持久化组件回归通过；实际模型/发送/返回仍需设备 |
| 11 | 并发与资源 | OCR、诊断、容量、调度及部分 UI I/O 已整改；BP-007 同步 I/O 仍有源码缺口 |
| 12 | 数据与通信 | 三仓储保护、OCR 身份、容量和原有隐私门禁；设备密钥/签名/留存及其他敏感证据未全面核验 |
| 13 | 异常稳定性 | 失败分类、部分线程/资源保护和压力夹具通过；BP-007、BP-010 未结 |
| 14 | 统一观测 | 有界异步截图/节点缺失/统一导出；实际故障现场及封存设备复核待验 |

### 结项与未结边界

- 自动化工程验收 PASS（以 reviewedHead 的实际 CI/XML 为准）；BP-001～013 均已实施相应整改，但不将部分整改、组件证据及 Android 未测项标成 CLOSED。第六阶段文档验收已记录，正式设备验收 BLOCKED。
- BP-007 仍有明确源码缺口：MonitorStoreRepository.init 与 RunDiagnosticsManager.init/recoverPreviousRunIfNeeded 在构造链执行目录、封存及读取；MonitorStore.setRunning 在同步锁内 commit（返回值未判定）与 beginRun/finishRun；RunDiagnosticsManager.writeMarker 仍存在同步 I/O 及失败处理限制；LocalReplyTaskRepository/LocalReplySegmentTaskRepository 同步锁及加密文件事务；MomoChatSessionSampleStore.beginRun/recordNodeTree/finishRun 同步 I/O（MomoSocialAdapter 的结构读取调用）。必须沿原调用者确定实际线程、事务提交和停止/重启因果，再迁移；不允许直接 apply() 或取消确认/安全门。此阶段未改生产源码，不能核销 BP-007。
- 设备验收最小矩阵：同一已核验 APK/插件签名的升级与冷启动，重复启停/授权撤销及进程中断；私聊2人→招呼2人→私聊续接并含头像/资料页暂态失败；浏览图片切换及 Back 后继续；故障截图/节点树及缺失原因、旧回调/封存后证据隔离；OCR 失败/重连、账本迁移/去重、长期运行 ANR/OOM/资源曲线与导出完整性。实际设备证据 NOT_RUN，具体时长/阈值不擅自设为通过标准。旧真机证据不自动迁移为本 HEAD 的新验收。
- 本轮仅更新现有审计台账、检查点与黄金闭环证据记录，未新增文件、规范、测试体系或生产变更。结项记录提交 SHA 与其文档 CI 以实际 Git/Actions 为准，不重复提交自引用状态。以后按现有治理执行已登记缺口，不另建治理阶段；不以本记录授权架构重建。

## 第五阶段集中收尾检查点（2026-12-01）

- 基线 PP `10cc23fa32cb9243984dd93f7b2fef2fe8578a80`，Freedom CI 46737481985 success。范围 BP-006/007/011/012/013；既有业务、手势、页面指纹、授权及导出 owner 不变。
- BP-011：RunDiagnosticsManager 的单个无排队截图 worker，既有平台回调/latch 仅在该 worker 等待，PNG 编码不占 UI；FIFO writer 仅冻结事件、提交工作及消费结果。封存关闭票据，拒绝迟到结果，写明失败原因；拒绝不可信窗口/代次，保留原 screenshot.png 及状态路径。
- BP-006/012：触发后5秒内准入、原25秒等待；新增 8 MiB 单图、32 MiB 单 run、128 MiB 位图内存保护，均为工程资源预算，不改业务配置。无容量或忙碌时明确缺失，不以事后图冒充故障现场。解绑旧服务截图回调。
- BP-013：节点路径保留实际失败原因，按精确触发序列写状态；只有有效 incident 关联才算已捕获，封存 AI 视图明确节点/截图附件及状态不一致。仍不能保证 Android 在所有故障时刻可截图或访问节点。
- 保留 R11 原有断言并增加非阻塞执行边界断言；在现有 RunDiagnosticsStabilityTest 增加3个独立测试，覆盖忙碌、完成/封存、迟到结果及单 worker 无排队。完整 CI 待验。
- 未完成 BP-007：冷启动诊断恢复、授权 commit/新 run marker、业务账本与样本同步 I/O 需与现有服务及持久事务所有权统一迁移，不能以异步 apply、提前成功或拆散封存事务来替代；BP-010 真机压力、截图实际时效/资源、设备异常注入未执行。未关闭候选。完整 CI 待验。

## 第五阶段第四批主线程与长期运行稳定性检查点（2026-12-01）

- 基线 PP `c53aec9af5f50c9c337f5fb7aada032fcfdfcb8a`；Freedom CI 46733626762 全部 success。仅 BP-007/010，保留 BP-011 与其他未结事项。
- 原诊断 owner 暴露只读启动就绪及有界等待；MainActivity 等待旧 run 的精确 latch 后重验权限、目标及运行请求；等待期间不发布授权，取消/离开页面丢弃迟到启动回调。MonitorStore 启动前就绪检查；不把持久授权 commit 改为 apply，不重建运行态。
- 现有单一综合导出入口、档案 owner/ZIP 校验、停止确认及封存后确认不变；档案恢复/扫描/轮询交 Activity 单个在途工作线程，UI Handler 只调度下一轮，销毁取消回调；停止前校验原运行上下文。
- AI 加密配置读取和保存移至工作线程，保存成功后才更新 UI，保存期间防重复；云端授权仍按既有 API Key 保存结果处理。现有诊断调度器 remove-on-cancel，重复封存请求合并，导出等待仅触发对应旧 run 的封存。
- 新增一份独立 JVM 资源保护测试（取消 2000 个延迟任务、5000 个普通事件滚动且保留故障/生命周期证据）；实际 CI 待验，不冒充 Android ANR/OOM 实测。
- 未完成：冷启动诊断恢复、授权 commit 与新 run marker 的同步持久化、业务账本及样本 I/O 仍可能阻塞；BP-010 真机长期运行/压力验证未执行。BP-011、BP-006/012/013 不混入本批。完整 CI 待验，不关闭候选。

## 第五阶段第三批 CI 编译修复检查点（2026-12-01）

- 基线 PP `caedf902c88fc66ecca1082b2ff7f78aefdd8fa4`；Freedom CI 46732139063：架构检查与 OCR APK 构建通过；主程序编译、测试作业及 CodeQL 均因 OcrReviewStore.kt:30 构造委托参数中未限定的 runCatching 隐式使用尚未初始化的 this 而失败。
- 仅将该调用限定为顶层 kotlin.runCatching，保留原诊断回调、容量策略、存储所有权和其他第三批保护；原检测及测试不变。
- 本地最小 Kotlin 构造函数复现：原表达式编译失败，限定顶层调用后编译成功。该复现不是完整 Android 构建，实际新 CI 与真机仍待验证。

## 第五阶段第三批 OCR 输入、插件与资源保护检查点（2026-12-01）

- 基线 PP `5f4d56479f5c19e57296edbaa11490fd3ceb2b6a`，Freedom CI 46727831935 success。范围 BP-004/005/008/009，不处理其他候选。
- 复用现有 OCR Host/Binding/Installer 的签名信任关系、动态发现、Binder 与安装入口；拒绝非匹配签名，下载 APK 校验后原子替换，不改签名配置、引擎、模型、选择优先级或 IPC 格式。
- 复用原 12000 维度与 128 MiB 单输入限额，增加 30 秒 FD 读写截止、保持 raw 声明长度校验；同一服务内输入锁串行解码且不占用既有 engineLock 等待 FD，编码缓冲不重复复制，原 worker 完成 PNG 编码后传输线程仅持字节并非阻塞写入，根图/crop/lease 原 L10 顺序保留。
- OCR 核验 Store 新证据准入采用 256 MiB、8192 文件/目录节点硬预算；含临时写入预留，拒绝超限并记录原因，不自动清理历史用户证据，既有手动清理可释放容量。容量参数为本次规范落实的工程选择，不改业务默认配置。
- 新增一份独立 JVM 组件测试（5项），原测试/门禁不改。完整 CI、Android 签名安装/绑定、FD 阻塞与解码压力、现有 OCR 业务真机耗时均待验，不关闭候选。

## 第五阶段第二批持久化与敏感数据保护检查点（2026-12-01）

- 基线 PP `648c9716f41ed4ee4ab10b7bd061a81b6abd701e`，Freedom CI 46725290045 全部 success。范围 BP-001/002/003、OWN-24。
- 复用已有 ConversationStoreCipher 与 Android Keystore AES-GCM 实现，原会话密钥/AAD/文件格式不变；回复整任务及分段账本各用独立密钥别名和认证上下文。原账本文件名、行字段、状态转移、请求键、发送收据、去重语义不变。
- 未加密历史账本全量解析后才原子迁移，保留旧行字节；损坏、空白无版本、未知版本、密钥不可用、认证失败、写入失败均不得冒充空账本；加密后才创建临时文件并同步原子替换。读取旧密文不生成替代密钥。真实旧 APK 降级兼容未承诺。
- 复用原业务只读确认边界，持久化异常返回 UNKNOWN，不发出成功收据；已有黄金业务测试与规则不改。新增一份独立 JVM 持久化组件测试，覆盖迁移、状态、去重、损坏、认证、写入失败；不建立平行黄金入口。Android Keystore、设备升级/异常断电、主线程 I/O 与全盘留存策略仍待专项验证。
- 本轮 CI、设备及读回结果以实际证据为准，不预写 PASS，不关闭未验项。

## 第五阶段第一批 CI 修复检查点（2026-12-01）

- 基线 PP `5cde14e1c5809580e6ac6cca8cea5eddc37827d0`；Freedom CI 46724059462：业务及动作安全通过，Group 1 的 171 项测试仅 L10 OCR ordered gate 失败；下游构建与 CodeQL 未执行。
- 仅修复 MomoChatMessageOcrProcessor.recognizeNext：四个提前退出分支恢复独立裁剪图先释放再通知，finally 保留兜底且检查对象归属和已回收状态。根图与批次租约仍由实际 worker 退出释放。
- 原架构检测、负向断言、业务测试、构建配置及其他第五阶段整改不变；现有 L10 有序 token 检查前后对照与负向替换通过，完整 CI/真机待验。

## 底层保护第五阶段第一批检查点（2026-12-01）

- 施工前基线 PP `7ccccc0e5030e842c2043cdaea8718050a9563eb`；Freedom CI 46720596407 success。
- 本批修复 BP-001/002 的三个持久化组件解析失败与原子替换边界、BP-004 的 OCR 编码输入预算、BP-009 的 OCR 位图归属和释放、BP-006/012 的 Incident 截图窗口匹配与缺失原因；复用现有组件，原数据格式、业务流程、手势参数与现有测试不变。
- 截图仅在已知窗口/页面代次一致时允许写入；缺失触发上下文的图片明确标记为后续上下文证据，不声称故障瞬间。原串行诊断等待仍未整改（BP-011）。
- 未完成：BP-003/005/007/008/010/011/013；BP-001/002/004/006/009/012 的完整运行时验证与独立失败边界仍待验，不关闭候选。原 AIOBS-004/005/006/007/010、R10-003、R09G-G06/G08 台账状态保留。
- 本次提交 CI、设备复核及读回结果以实际 Git/Actions 为准，不预写 PASS。

## 底层保护规范正式接入检查点（2026-12-01）

- 施工前基线：PP `5fdaec9fd562889477f553d0185a0d1e6a1b29a7`；上一轮 Freedom CI 46718576587 已通过。
- 经授权新增 11～14 四份强制规范，原 01～10 正文及生产源码、业务测试、CI 配置不变。
- 现行汇编与完整性清单按当前 01～14 实际正文重新生成；修正接入前已存在的 01 元数据与汇编旧前言不一致。原始归档不变。
- 复用现有文档完整性检查，验证有序分片、清单、现行汇编及任务索引，接入现行架构检查；不恢复历史源码冻结。
- 本次仅文档接入及必要文档检测，底层实现和独立失败边界仍待第四阶段核验；本次提交的实际 CI 与读回结果以 Git/Actions 为准。

## 当前规范体系收敛交付检查点（2026-12-01）

| 字段 | 当前记录 |
| --- | --- |
| repository / branch | ttiaogou/FRDM / PP |
| reviewedHead | f35b3e35f46a9d164ef008ab8639fba00f4e6b7f |
| reviewedTree | a5c2191e512380c587604c04a7c1b0e771bedf0e |
| 当前任务 | 用户授权的四阶段规范职责收敛，作为一个原子提交交付 |
| 变更范围 | 全局九条架构规则迁入 AGENTS；01/03/09 技术分片等义引用；NAVIGATION 与相关审计说明去重；汇编及完整性清单同步 |
| 不变约束 | 原归档、技术参数、算法、概率分布、执行条件、真机行为及现有测试和 CI |
| 规则冲突 | 设备行为变更的复测条件口径不一致；本轮不降低设备行为基线的必需复测约束，留待单独授权裁决 |
| 验证状态 | 文档迁移与内容完整性待提交后读回；CI 和设备测试以实际结果为准 |
| 后续事项 | 核验 Actions 及文件完整性；继续梳理未决冲突，避免历史证据变成独立施工规则 |

## 上一次检查点（原文保留）

| 字段 | 当前记录 |
| --- | --- |
| repository / branch | ttiaogou/FRDM / PP |
| reviewedHead | bc08a0d009a32f6fcd110868cba40a6f7ec0253f |
| reviewedTree | 0998cfe14afa107e4622274983cc325732bd0d2b |
| 已验收工程基线 | PP fe8a580f3f2ef00bd73de915fc8ef15b84ac8894；[完整 CI 46275570577](https://github.com/ttiaogou/FRDM/actions/runs/46275570577) completed/success |
| 当前任务 | PP CI：用户要求开发阶段不强制固定签名，修复缺失签名 secret 导致的两个 APK job 失败 |
| 当前状态 | 固定开发签名改为可选；默认 Debug 签名可独立上传，已配置固定证书时仍验证一致；新 CI 待验 |
| 验证策略 | 保持五 job、独立构建、全部架构及业务回归、OCR 单测、CodeQL；新增缺 secret、默认 Debug、已配置证书、错误签名及无效密钥专项测试；实际 CI 待验 |
| 设备验收 | 用户认可 150454-430 2+2+2 及再次进入招呼列表、150757-156 拦截成功与 1/2；详见 [永久行为基线](DEVICE-ACCEPTED-BEHAVIOR-20261129.md)；APK SHA 未核验，历史其余未覆盖场景保留 |
| 当前职责建档 | 32 项：A 16、B 12、C 4；证据基线仍按职责表，不虚报逐方法核查 |
| 台账 | 54 项：RETAINED 3、CANDIDATE 16、OPEN 3、LIMITATION 1、DEFERRED 1、CLOSED 8、VERIFY_PENDING 22 |
| 工作区 | 远端 Git tree/compare；无本地 checkout 验证 |
| 改动范围 | 共享 CI 签名脚本、android-build.yml（步骤命名）、R09-F Python、ArchitectureBoundaryTest、当前检查点；不改生产业务、Manifest 或正式签名配置 |
| 下一阶段 | 核验本轮五 job、两 APK 上传；默认 Debug 跨 runner/run 证书可能不同，设备绑定与覆盖安装未验 |

## CI 修复：固定开发签名不再强制（用户授权 2026-11-29）

- 前次 [CI 46284814785](https://github.com/ttiaogou/FRDM/actions/runs/46284814785)：架构、全部业务回归、CodeQL、两 APK assemble 及 OCR 单测均成功。两个 APK job 唯一失败为 FREEDOM_DEV_KEYSTORE_BASE64 为空、FREEDOM_DEV_SIGNER_SHA256 缺失，导致上传跳过。
- 用户明确当前开发阶段不需要固定签名。缺少 secret 时沿用 AGP 默认 Debug 签名，只检查 APK 自身签名有效，不要求固定证书，正常上传；有配置时继续严格验证固定证书，配置错误不得回落。原有 signature 级 IPC 权限及 release 签名不变。五 job、两次 APK 构建与两份直接上传保持。
- 默认 Debug 不保证两个 runner 或前后 run 签名相同，因此不能承诺 OCR 服务绑定、跨版本覆盖安装或长期升级兼容；不宣称真机已验收。交付规范正文仍由用户自行维护。

## CI 主程序与 OCR 独立并行构建（历史）

- 恢复 2026-11-22 五 job：arch-guard 后 test、build-freedom-apk、build-ocr-plugin-apk、codeql 并行；主/OCR 各 assembleDebug 一次、各自直接上传，OCR 单测仍在上传后执行，无精简版、候选传输、发布等待 job。CodeQL 编译不打包。
- 保留 signature 级权限及已有 release 签名配置。仅接入可选固定开发 keystore Gradle 属性 freedomDevStoreFile；可信 PP 非 PR 构建从同一仓库 secret FREEDOM_DEV_KEYSTORE_BASE64 恢复标准 Android debug 格式开发密钥（androiddebugkey/android），分别校验 APK signer SHA256 与该密钥证书一致，缺失密钥时保留编译检查但拒绝上传并使 CI 失败。禁止回落到随机签名配套工件。私钥不入源码、不作为 cache 或 artifact 上传，构建后删除临时文件。PR 和其他 ref 保留编译与测试，不发布随机签名 APK。
- GitHub 连接不支持 secrets 管理，无法确认实际密钥配置；首次迁移可能需要原合法签名或用户备份后重新安装两应用；同密钥、接口兼容后主程序更新不要求 OCR 更新。当前 OCR 每轮 CI 仍构建一次，按变化触发发布是另一个可选优化，不在此轮增加机制。新 CI 未完成，交付规范正文由用户自行维护。

## CI 产物上传与源代码验收分离（上一轮历史）

- 用户明确区分 APK 构建产物与源代码验收：构建及配套签名成功即可上传，业务回归/CodeQL 失败仍阻断源代码验收，禁止把红色 CI 或未完成检查当成通过。取消 publish-apks 及跨 runner 候选打包、下载、重复上传；不修改交付规范正文，原说明与现行授权的差异由用户后续维护。
- OCR 单测在同 runner 两件上传后执行，取消时不执行，失败照常使 job/CI 失败；不移除原 Gradle 测试，不改变签名、权限或生产源码。架构门禁仍先于构建；测试/扫描/构建三个 job 仍并行。
- 上轮 CI 46282535084 已确认架构通过及三个分支同时启动，查询时未完成；本轮完整 CI 及实际工件待核验。

## CI 去除重复构建（上一轮历史）

- R09-F 5608cf2873c5e9e96104ea8caec1cc8805532457 增加同 runner OCR 配套构建，独立 OCR job 同时保留；历史精简对比仅少 1806 bytes。CI 46275570577 精简构建 61s、配套 OCR 45s、独立 OCR 测试及构建 39s。
- 保留同 runner 原 debug 签名策略，主 APK assemble 一次，OCR testDebugUnitTest + assembleDebug 一次，移除重复的独立 OCR job 和例行 shrink 对比；保留可手工使用的 Gradle shrink 参数，不更改生产构建默认配置。CodeQL 仅编译源码，不算 APK 打包。发布仍要求架构、测试、CodeQL、配套构建全成功，并校验两件 SHA256。
- 前次 CI 46281730131 实际架构通过，16:04:37 UTC 四个分支同时开始；前次 Kotlin ArchitectureBoundaryTest 仍要求旧五 job 及三工件上传，本轮迁移对应断言，不删除该测试或业务断言。前次完整 CI 尚无确认成功证据，新 CI 待验。

## CI 并行构建证据（上一轮历史）

- BGP-03（96f7c87b5aa6b963798a17339b20ca17fed1d0ef）将 build-freedom-apk 的 needs 从 arch-guard 扩为四个 gate。CI 46275570577：架构 129s，测试 221s，OCR 62s，CodeQL 328s，主 APK 289s；主 APK 在架构完成 333s 后开始，整轮 755s。
- 现行方案：主 APK 构建恢复只依赖 arch-guard；普通、精简与配套 OCR 仍在同 runner 构建和签名校验，内部候选仅作 job 间传输、保留 1 天，非正式交付。发布 job 依赖全部五项前置成功，校验候选 SHA256 后才发布原三份正式工件。候选仍对有 Actions 工件访问权限者可见；不作为验收或正式交付凭据。
- 独立 OCR 构建与配套 OCR 构建有重复编译成本，但分别承担独立测试和同签名交付，暂保留。CodeQL stub 按现有兼容用途保留，不删除。无生产职责变化。新 CI、APK 实物、实际性能待核验。

## R11-B 证据

- 真机日志 169 条 WARN，16 份 incident，153 次拒绝。正常滚动的固定 UNKNOWN 说明、常规就绪转换等被旧关键词分级当作警告。原日志保留，只对已观测的精确正常 legacy 记录识别时间前缀及结构化说明；WARN 取证入口复用同一分类。真实未知页面、超时、失败和明确声明级别不降级，原有事件容量/高严重级别预留不改。新增真机样例正负向测试。
- 原 ZIP 清单复核：incidents/page_nodes/page-1.json 已登记相对路径、大小和 SHA256，实际哈希相符；不改导出或 manifest。诊断节点文件及日志证据分开保留。新 CI/设备验证未执行完成，不推断全部告警为误判。

## R11-A 证据

- 用户照片显示动态加热为系统通知行，有红色 1 徽标且无普通时间戳。原分类器精确系统名称名单遗漏，可能被归为 UNCLASSIFIED；seq1431 私人未读=0、未分类=2、全体未读=1，随后滑动到 seq1477/1481 才出现边界候选；无同次行名称证明，不宣称唯一因果。
- 仅新增精确名称，复用既有 privateBoundaryReadStatus(SYSTEM_ENTRY)=READ，原始未读徽标仍 UNREAD，禁止点击入私聊。原真实私人未读及未知未分类、稳定两次、恢复账本等保护不改。新增分类到业务边界回归断言，既有 l07cSystemBadgesAreReadForBoundaryWithoutChangingRawStateOrEligibility 等仍执行。新 CI/真机未验。

## R10-B CI 修复证据

- CI 46152556918 架构 job 141002125916：243 tests，3 failures；同一 PP reduction 规则指出 AppCompositionRoot 的 PageRuntimeLifecycle 引用 4 > 2。其他四个 job 跳过，不推断编译通过。
- 将原 reconcileUnclassifiedPage 返回值改为只读观察结果：仅同代次、允许观察、未处于交接或 STOPPING、且仍然未确认时返回 true；首次转入未确认、已确认、旧代次返回 false。原状态转移及写权门禁不变。组装层复用返回值并校验同一 session，不自行增加生命周期判定。实际文本引用：AppCompositionRoot 4→2，RunSessionCoordinator 33→33；原架构 verifier 和阈值不改。
- 原协调器回归增强首次/持续/旧代次/恢复断言，原测试仍保留；精确逆向复原前一 CI 源码，R00/R01 原清单不变。完整 CI 和真机待验证。

## R10-B 本轮证据

- 全局统一观察入口覆盖私聊、招呼、动态任务；连续观察仍 UNCLASSIFIED 才触发通用取证，准确包名/窗口 ID/代次匹配且 5 秒内的页面类告警可以触发；拦截/图片现有子事务明确证据失败在原 wait 回调触发，正常发送中、手势等待和退避不触发。无新调度器/任务授权。
- 共用 MomoSocialAdapter 只读 captureAnomalyPage；目标包、当前窗口、runId 重验，NONE 文本模式，480 节点、48 深度、300ms；每轮至少间隔 1s、单份写入在途、诊断 warning lane 容量检查。重复结构及原因在 writer 去重；窗口/运行代次或原因变化可保留新证据。
- RunIncidentEvidenceStore 原 writer 内独立异常节点保留 16 份、每份 128 KiB（最多 2 MiB/轮），结构 JSON 原子写入 incidents/page_nodes/page-N.json；普通 64 份预算/标准 16 份不变。超限不覆盖既有现场，过大缩减节点并保留截断信息；故障时也可能因窗口切换、无根、写队列满或容量耗尽未采到，不把取证变成业务前置条件。
- 原诊断 manifest、ZIP 组合以及 incident history 复制校验包含异常节点文件，只有节点证据没有日志 incident 的轮次也保留；原历史 20 轮/16 MiB 上限仍生效。仅有精确窗口证据的告警才参与，未覆盖每个无上下文错误或崩溃后的页面；不为故障而持续采样所有节点。
- 原 R05/R08/D01/R10-A 精确逆向经 R10-B 归一后继续核验，原 R00/R01 清单和 S0 不修改。新源码/测试未本地 Gradle 执行；真机、实际 ZIP 尚待验。

## R10-A 本轮证据

- 拦截设置页行已确认时不再读取 tv_user_name/原聊天标题；缺少状态标签可打开弹窗，不视为 OFF 或成功；实际 switch OFF 才切换，ON 才确认，之后允许已验证开关的返回路径。状态明确 OFF 则仍重新核验，不盲目切换。
- 统一入口对非独立业务页面优先复用当前子事务的实际组件证据；独立页面匹配优先、原聊天身份返回确认、父租约/运行代次、窗口、实际命令 permit、检查点、用户触摸及 UNKNOWN 门禁全部保留。MomoPrivateFollowUpController 和 RunSessionCoordinator 不新增或改变权威状态。
- 图片发送审计：WAIT_FREEDOM/WAIT_SELECTION 补用原 ownedSelectionTarget/ownedSendTarget（后者保持原相册 windowId 和代次条件）；保留原相册/目录/重试弹窗证据及具体发送防重复门禁。图片发送没有本次真机复现证据。
- R10-A 精确修改指纹及逆向可恢复全部四个前置源码/测试 blob，D01-D3 与 R05-F 历史重建保持；M04 冻结动作解析器不改。原 SETTING_STATE_UNKNOWN 等待断言仅按已授权的确认行可打开/已验证可返回规则更新；未知页面和弹窗证据不足仍 WAIT。
- 无本地 Gradle 或真机执行结果；本次报告不宣称通过。异常节点采集另一个已约定提交，不扩大本次。

## 批次进度

| 批次 | 状态及证据 |
| --- | --- |
| G01-A | 完成：[引用及冻结核查](FRDM-PP-G01-A-DOCUMENT-INTEGRITY-AUDIT.md)，46134802486 success |
| G01-B | 完成：[现行架构说明](FRDM-PP-G01-B-CURRENT-DOCUMENTATION.md)，46135597745 架构 gate success |
| G01-C | 完成：[历史归档](FRDM-PP-G01-C-HISTORICAL-DOCUMENT-ARCHIVE.md)，46136302512 架构 gate success |
| G01-D | 完成：三文档已建，46136977140 架构 gate success |
| G01-E | 完成：导航及精确保护接入，46137618668 完整 CI success |
| G01-F | 累计差异、规范、归档、结构及已验收基线复核完成；完整 CI 46139876328 success |
| D01-A | 只读核心链路审计；遗留引用未穷尽 |
| D01-B | 独立节点 ZIP 退役子项实施，修复提交完整 CI 46142186044 success；剩余缓存/旧接收器未收敛 |
| D01-C | 三范围统一导出已实施；完整 CI 46143262439 success |
| D01-D1 | 旧批量 ZIP 打包器退役；完整 CI 46144656958 success |
| D01-D2 | 旧节点检查器四个专属组件退役；完整 CI 46145903809 success |
| D01-D3 | 用户专项授权 S0 节点旧广播及重复缓存退役；完整 CI 46147357411 success |
| D01-D4 | 扩展全仓引用及专项回归；完整 CI 46148339153 success |
| D01-E | 工程验收通过；真机未执行；候选问题保留 |

## G01-F 复核及验收证据

- G01-A 前基线 a61a7cf736a5e98d98b1325f7a244865e59b8805 与 G01-E HEAD 完整未截断 tree 比较：925 → 936 blob；Git compare 5 commits ahead、0 behind、50 renamed / 11 added / 10 modified（Git rename 为相似性分类）。仅两份非 Markdown 差异：G01-A 新增文档扫描器、G01-E 原 R01 测试追加；778 个原源码/规范/冻结清单/CI/Gradle 等保护范围文件 blob 一致，436 个物理 main Kotlin 文件不变。没有生产源码、业务测试、构建及工作流变更。
- AGENTS 旧 blob e0879a754be35699d0cc8741caa4e31cccd1aa1b、新 blob edb31ea66ae4ff5f6fd8aea0dd3b347c7cf8352f；原全文 7238 bytes 为新全文 9563 bytes 的完整前缀。十份规则 blob 与原 R01 一致；R01 原清单 033bb92c5bc369ba7d7e315ac11fd3bfc9b513a7，INTEGRITY.json 718949976c8ec98598f247fdd5d854e815101c03 均未变。现有 R01 精确迁移保留全部旧测试，新增三项结构/逆向验证。
- 归档索引 53 项逐一比对：52 项原 blob 完全一致，旧 ARCHITECTURE.original.md 的 7 处链接反向恢复后全文与原文完全一致。重点检查 AGENTS、三份治理文档、归档索引 218 处仓库内部路径链接，无缺失目标；全仓词法扫描不证明外部 URL、锚点或动态路径有效。
- [G01-E 架构 job 140956354191](https://github.com/ttiaogou/FRDM/actions/runs/46137618668/job/140956354191)：216 Python tests、三项新增测试均 ok、ARCHITECTURE CHECK PASSED；936 tracked / 934 text / 2 PNG / 110 文档及配套 / 0 链接异常候选。Unit tests and reports、Build Freedom debug APK、Build OCR plugin debug APK、CodeQL 均 completed/success。
- [G01-E APK job 140956846775](https://github.com/ttiaogou/FRDM/actions/runs/46137618668/job/140956846775) 实际日志三次 BUILD SUCCESSFUL，R09F_APK_SIGNING_PAIR_VERIFIED SHA256=716ffba13bbb5019717d9eecfc21b793353005138a31ea1cdbafe607954b7220。普通、精简、OCR 工件均存在且查询时未过期；为同 run debug 配套，不是长期正式签名合同。
- 台账 DOC-007/008 依据 G01-E 完整 CI 与 G01-F 实际复审关闭；其余 R09G-G01～09 及 GOV-001 保留原分类。职责表 A/B/C 不改变；尚未穷尽逐方法状态读写、动态调用图及全仓语义去重，不将结构验证当作全部 AI 合规或设备通过。用户延期真机 F01–F12 仍有效。
- 此为治理工程基础设施验收，不是新增生产架构，不是对任何历史候选代码的删除授权。历史索引见 [归档](../archive/README.md)。

## D01-B 本轮证据

- 基线 S0 Service blob 2ee39d722c21947e1a73305ec8559e1f0226cdc8；其旧高亮接收器仍读取 LatestAccessibilityNodeDump。禁止为清理缓存而擅改 S0。
- MainActivity 7e4148b1006924f66b11308f394b7752279f0984 → 94a8c122f60d52f24d59b4edb96d212a7d6a295d；LatestAccessibilityNodeDump 0373e7e20e2d921aebb2559fe910a6c7aed22c67 → 2d636faa98ed11fdecae133692ab3b4ff720905e。两文件均仅删 70 行，精确逆向重建原文。新检测 [D01-B](../../tools/architecture/test_pp_d01b_node_zip_retirement.py) 保留原 R08-D 历史逆向，R00/R01 追加准确 S1/证据 pin，未删减原断言。
- 保留现有运行诊断、归档导出、可视化布局保存、自动监控摘要及缓存读写；D01-C 未施工。无本地 Gradle/真机结果；新提交 CI 状态以后续实际 Actions 为准。

## D01-B CI 修复证据

- [CI 46140766984](https://github.com/ttiaogou/FRDM/actions/runs/46140766984) 对 6dc090025ab32234804efe415b6f7bf295416056 completed/failure：架构及资源、Freedom APK、OCR APK、CodeQL 均 success；[单测 job 140966463064](https://github.com/ttiaogou/FRDM/actions/runs/46140766984/job/140966463064) App 961 项中 1 项失败，FloatingWindowLifecycleBoundaryTest.runRecordsZipExportRemainsIndependentOfTheFloatingWindow 第 106 行仍要求已授权退役的 launchNodeDumpExport() 存在。
- 仅把旧存在性断言迁移为禁止入口及方法存在，更新 logExport 方法截取边界；原有悬浮生命周期、保存、回读、清理及其他断言不变。原测试 blob b7e725a22c349128aa720bf32fa8e13f95336ca9 → 9dc38c8285e88d2d30f033f414f46b7111e6eab2；R01 保留原清单并追加精确新 pin 与逆向重建检查。生产源码不变，新 CI 待验证。

## D01-C 本轮证据

- MainActivity 94a8c122f60d52f24d59b4edb96d212a7d6a295d → 099ca52fb0d6dcf1ae9d394fa624725f5d233a3c；综合范围默认全部已封存样本，选择等待封存时复用原确认、轮询，保留原归档选择路径。诊断、归档、综合共用 createExportBundle、SAF、回读和保护性清理；未改请求码及保存事务。
- SessionSampleArchiveManager 7840a6f0f279bd4b6f33bc6814c6e053eed059ae → c1527cfb178dffd2b429924f0a245cb6327edde3；只修正关联历史报告兼容条件，排除 active/finalizing、未关联历史封存要求与删除授权不变。
- [D01-C 精确迁移测试](../../tools/architecture/test_pp_d01c_combined_export_migration.py) 接入原 R00/R01/D01-B/R08-D 历史链；[组合导出测试（历史）](https://github.com/ttiaogou/FRDM/blob/5454508c90b1f979e42287edfafca2d1ffcdf43b/app/src/test/java/com/freedom/ui/logs/D01cCombinedExportTest.kt) 覆盖双样本共享关联诊断、未封存、旧关联与未关联历史、独立异常、无样本情形、清理保护。新 CI 待验证，未本地构建/真机测试。

## D01-D1 本轮证据

- 基线 2f5a7a4aa0325cf14cc1163ffc280f56d8d2122a；[CI 46143262439](https://github.com/ttiaogou/FRDM/actions/runs/46143262439) 五个 job 全部 success。分批扫描同一 Git Tree 中 App main 239 个 Kotlin/Java/XML/AIDL/JSON/properties 文件，旧方法仅自身定义，明确已见两处单测调用；不将词法扫描冒充全仓动态调用分析。
- SessionSampleArchiveManager c1527cfb178dffd2b429924f0a245cb6327edde3 → f64aa840ffb36e8ae9a679af9bbcb2af7fc1efe5，精确删除旧方法 61 行；现行 createExportBundle、cleanupAfterVerifiedExport、源指纹与封存保护逐字节不变。
- SessionSampleArchiveManagerTest 755a8f1aa7c51037e3c1036223ea9e733d313423 → efbc15dfc2c46e3c976caa10270e07c34aa2fa25；旧多归档隔离、内容和源保护迁移至当前 samples/runId 结构，旧至少两条限制退役，验证单条有效及空选择无诊断拒绝。新增 [D01-D1 精确迁移与全模块引用门禁](../../tools/architecture/test_pp_d01d1_batch_packager_retirement.py)，串接 D01-C 历史逆向，原清单及 S0 不变。新 CI 待验，无本地 Gradle/真机结果。

## D01-D2 本轮证据

- 基线 080fcd17a43f919898435a720806b1d9b8440cb4；[CI 46144656958](https://github.com/ttiaogou/FRDM/actions/runs/46144656958) 五个 job 全部 success。接续 D01-D 首段 App 112 个文件引用扫描，对 D01-D1 基线其余 127 个 App main 文件扫描；四个候选标识仅在四个专属文件自身/组内出现，未声称穷尽动态调用。
- 退役 S1 旧检查器文件及 blob：NodeInspectorDialog.kt 4ed1964e5f932df8ce3a02c72821e7e801f0d648；NodeInspectorBoundsMap.kt ab0dff47ab04ea956eede8d2ba9345177f577629；NodeInspectorTextFormatter.kt a6c7dbb92e20257fc41ad774ea6a4519a8d7b631；NodeCapturePresentationPort.kt dcea2c8aefabbd712435273a9262fcd51ec75f2d。原 manifest 与 S0 不变，R00 校验旧 pin、精确缺失与其它全部源码；新增 [D01-D2 检测](../../tools/architecture/test_pp_d01d2_legacy_inspector_retirement.py)。
- AccessibilityInspectorPipelineBoundaryTest 14aa980f91bd9478b45b95790593439bd27167aa → 8acfe58fc2d9d9f6f6d6e0958a794c8b4b0e8bbb；只迁移旧 Activity 两项展示测试，逆向可恢复原文件，剩余 Service/窗口/预算/触摸/隐私测试原文不变。现行浮动搜索同步计算，旧 Activity 的 160ms 独立 executor 契约不再适用；不宣称性能等价、不改动现行搜索，后续独立性能评估。现行悬浮可视化、归档、Service、缓存、监控及共享 core 工具均未修改。新 CI 待验，无本地 Gradle/真机结果。

## D01-D3 本轮证据

- 基线 880aed8170612c9947caeca18e94301c9c8c089f；[CI 46145903809](https://github.com/ttiaogou/FRDM/actions/runs/46145903809) completed/success。接续 App main 235 文件引用扫描，旧四广播无其他发送者；仅作用于已授权节点旧链路，不将词法扫描等同动态可达性全证明。
- S0 FreedomAccessibilityService 2ee39d722c21947e1a73305ec8559e1f0226cdc8 → 22d1c7743405d93be4f89013c927bc6f74ba5c0f，精确删除旧手动 receiver、两个旧高亮处理器、旧分支/注册/缓存引用及专属 imports/getter；原 manifest 不改、其余 75 个 S0 pin 不改。保留现行三个广播、统一事件入口、生命周期及手势校准。
- MonitorActions 7178c1ab450d2f907654ca99b18074380b85d4ce → 33ba225388dd5db5cfc82fcbec2cb8d056c27ce9；AppCompositionRoot 0aed30d8527e25c3ac9d732b194a1f9aaf145b6f → 2611f7d457dbff02c2c4aef116714b86dfa8c7ef；MomoSocialAdapter e92cb4a3348146fa055fd3aa2b6abda2dac80824 → 8af64ca8d467e4d1eea9e8b2a7cdd411b2cee95f；AccessibilityTreePreviewUseCase 0ae9544e71ac944c2090b643ea755ddfedfe6f27 → ea7326f8099a31a976ead6904155fe63f37fc3e7。旧缓存 2d636faa98ed11fdecae133692ab3b4ff720905e 完整退役；监控运行门禁、350ms 防抖、串行扫描及结构化摘要原行为保留；归档记录原文不改。
- 新增 [D01-D3 精确迁移检测](../../tools/architecture/test_pp_d01d3_legacy_node_cache_retirement.py)，八个修改的生产/单测源码可逆向恢复；历史缓存内容仅在测试证据中保留，继续串接 D01-B、D01-D2、R05-H、R08-F 旧逆向。原安全断言仍作用于现行链路或历史精确证据，不把旧单节点重新定位机制宣称为现行功能。完整新 CI 待验，无本地 Gradle/真机结果。

## D01-D4 本轮证据

- 8b51829fd256af52559bfba5c0549dc80a05c028 对应 CI 46147357411，五个 job 全部 success，233 项 Python 测试，D01-B/C/D1/D2/D3 16 项专项及 R00/R01 冻结门禁全部通过。Git Tree 937 个 tracked 文件，459 个 main 源码及文本资源（app 234、business 118、core 58、gesture 21、ocr-plugin-api 11、ocr-plugin 17）。已有门禁覆盖各自范围，不将全部 tracked 文件宣称为已逐个读取。
- 新增 [D01-D4 全仓引用及专项回归](../../tools/architecture/test_pp_d01d4_node_export_reference_regression.py)，基于 git ls-files 检查运行源码、构建配置、旧广播字面量/参数、旧组件测试 import；保留历史证据及合法负向断言。检查三范围唯一打包、回读再清理、源数据保护、节点职责、窗口变化及生命周期；输出共享候选引用，不禁止合理使用。新 CI 待验，无本地 Gradle 或真机结果。
- D01-013/014 新增候选：可视化失败分支保留当前快照的契约需决议；共享类型/工具引用待新门禁输出及语义核验。生产源码未改。D01-001～012 仍待真机，历史状态原样保留。

## D01-E 最终集成验收证据

- PP de167db5ca40c4b12dd12b541229b88434a52586 对应 [CI 46148339153](https://github.com/ttiaogou/FRDM/actions/runs/46148339153) completed/success，Architecture 140989188803、Unit 140989567134、Freedom APK 140989567094、OCR APK 140989567207、CodeQL 140989567126 全部成功。实际日志：237 Python tests（D01 专项 20 项），R00/R01 通过；新增扫描 runtime/config=476、test-source=279、tracked=938，通过其限定词法覆盖及负向检测。并非全仓动态调用穷尽。
- 与 D01-A 基线 285c3d123d533e26aa68f3d2fab5d5b968329504 比较，两棵完整 Git Tree 未截断，7 commits ahead/0 behind，32 个文件变化（新增7、删除5、修改20）；生产涉及12文件，新增97行、删除1684行、净减1587行，含 D01-C 新功能；不是前述仅清理阶段的累计净减数。原 R00/R01 manifest、AGENTS、android-build workflow 原 blob 不变；S0 唯一获授权 Service 迁移受精确 pin 及逆向保护。
- 三范围入口共享 MainActivity 唯一导出事务，SessionSampleArchiveManager 唯一打包/回读校验/保护性清理；GlobalNodeLayoutVisualizationUseCase 实时快照、自动 MonitorStore 结构摘要、MomoChatSampleNodeTreeStore 历史证据各自独立。D01-001～012 工程通过但 VERIFY_PENDING；D01-013 可视化失败仍保留快照待契约/设备复核；D01-014 NodeCaptureSource 仍供 NodeInspectorValidationReport 使用，planner 仅见定义/单测，独立审计；NodeTargetResolver/NodeTreeIndex 有有效生产引用，保留。
- CI APK 工件：[普通版](https://github.com/ttiaogou/FRDM/actions/runs/46148339153/artifacts/15264847619)、[精简版](https://github.com/ttiaogou/FRDM/actions/runs/46148339153/artifacts/15264986392)、[配套 OCR](https://github.com/ttiaogou/FRDM/actions/runs/46148339153/artifacts/15264877229)、[测试报告](https://github.com/ttiaogou/FRDM/actions/runs/46148339153/artifacts/15265175016)，复核时均未过期；构建日志签名配对验证通过。未实际下载/安装工件或执行本地 Gradle/adb；不得把 CI 签名门禁等同设备验签。

### D01-E 真机专项清单（全部 NOT_RUN）

使用同一 CI 的配套 APK、授权测试设备/账号及脱敏样本。先备份需要保留的数据：导出成功回读后会清理符合条件的源数据。记录 APK/系统/目标应用版本、设备/时间、runId、实际操作、脱敏 ZIP 清单及日志；不要上传原始会话正文。

| 编号 | 场景 | 预期 | 状态 |
|---|---|---|---|
| E01 | 普通版及配套 OCR 安装、授权、绑定；精简版单独复测 | 服务/悬浮窗、OCR 正常 | NOT_RUN |
| E02 | 主界面及悬浮采集与导出 | 三范围一致，综合默认，独立节点 ZIP 不再出现 | NOT_RUN |
| E03 | 实时节点边界、层级、多窗口、搜索与布局保存 | 只读当前目标，JSON 不含文本/描述；检查同步搜索响应 | NOT_RUN |
| E04 | 页面/目标切换、清除、中断/断连；无可见边界及浮层附加失败 | 正常生命周期清空旧快照；失败后层级留存行为记录供 D01-013 决议 | NOT_RUN |
| E05 | 动态浏览与停止 | 自动预览摘要、调度停止及业务隔离，无旧缓存入口 | NOT_RUN |
| E06 | 正常采集封存、完整采集归档 ZIP | 历史节点、样本、截图/OCR及关联诊断按实际采集存在，运行 ID 隔离 | NOT_RUN |
| E07 | 仅运行诊断 ZIP | 日志、已封存诊断和异常证据，不复制活动目录或停止任务 | NOT_RUN |
| E08 | 综合 ZIP（空样本、多样本、活动采集） | 已封存全量、关联历史兼容、证据去重；当前采集需明确停止并完成封存或仅导出已有封存 | NOT_RUN |
| E09 | SAF 取消、保存失败、回读失败 | 原始数据保留，失败提示明确 | NOT_RUN |
| E10 | 成功回读及清理 | 只清理校验且符合资格的已导出源；保留活动、变化、被引用数据及新日志，业务运行不受意外影响 | NOT_RUN |

真机状态需由实际设备证据更新；原 R09-F F01–F12 不被此专项替代。当前记录提交不自引用 SHA/CI，也不为记录其成功反复制造提交。

## D01-F 本轮证据

- 施工初始 R10-B fa6c3b76d23e237d4c79eb1d2ccfef8776f18b68，[CI 46153406059](https://github.com/ttiaogou/FRDM/actions/runs/46153406059) 五项全部 success。提交前 PP 前进 R11-A/B，最终基线 04d704ef6137465f23c46768fe1fb5d4274e850a，[CI 46155874225](https://github.com/ttiaogou/FRDM/actions/runs/46155874225) 初查运行中。完整 tree 重新核对并保留 R11 变更及历史证据。用户截图显示三个按钮；授权唯一综合入口。
- MainActivity 099ca52fb0d6dcf1ae9d394fa624725f5d233a3c → 775008a3cc80927a913e569aa438c8e038dbad59；LogRecordsDialog cc26e51c6a2fb3788359b189ca23f979e1371f4f → 468cbf7f53b5cd88fed715847b09392d25fbabae。仅删独立诊断/归档按钮、launchLogExport、showArchiveExportActions、showSessionSampleArchiveExportPicker、confirmSessionSampleExport（含专属对话框），移除旧 picker 默认回调并更新封存提示。综合导出仍明确 includeAllDiagnostics=true、最近展示日志及全部已封存样本；有活动采集时保留仅导出已封存/确认停止并等待封存两种操作，不停止任务的默认选择不变。底层打包/回读/清理、诊断 writer、异常节点证据、布局保存及节点可视化不改。
- [D01-F 精确迁移与单入口检测](../../tools/architecture/test_pp_d01f_single_export_entry.py)；原 D01-B/C/D4、R08-D 历史逆向继续核验，Kotlin 浮窗两个测试文件迁移过期 UI 契约；原 S0 与冻结清单不改。新 CI 待验，无本地 Gradle 或真机验收。
- E02 现行预期改为主界面/悬浮入口均仅一个综合导出按钮。原 E06/E07 独立导出入口已退役，改为验证综合 ZIP 中对应采集/诊断子目录及内容；E08–E10 仍按原安全约束。保留 R11-A/B 最新真机证据及待验证项。

## 接续维护

- 每次获授权施工先读现行规范、[职责表](RESPONSIBILITY_MAP.md)、[台账](AUDIT_REGISTER.md) 和本检查点，核实实际 PP HEAD；只读或禁止写入任务不擅自维护文件。
- 更新真实受影响职责/问题及证据；如无职责或问题变化，不强制改写对应文档。检查点在下一次获授权任务核实前一提交实际 CI 后更新；不把未知结果填 PASS、不为追写结果反复触发无意义提交。
- 继续复用原有架构和业务测试。现有治理结构门禁保护编号、记录及导航，不证明所有业务无重复。GOV-001 与 R09-G 候选按独立授权逐项处理；F01–F12 设备结果仅在有实际证据后更新。

## M01-E2 详情页主动搜索恢复覆盖

- 审计基线 PP b5d8452eb7368fe722f31d82520178ff9156b2df；完整 CI [46175350805](https://github.com/ttiaogou/FRDM/actions/runs/46175350805) success，同提交 46178218023 cancelled。设备日志显示恢复型详情页身份采集前无可见消息头像，原 M01-E 被身份准入及恢复排除条件阻断。
- 复用 AiReplyObservationRuntime 和 ChatMessageReadCoordinator；既有选中会话、检查点无发送请求的恢复会话、已确认的列表到详情恢复绑定共享搜索。仅搜索结构探针单独复核新鲜窗口、页面、代次与租约；普通消息读取/OCR/草稿/历史/发送准入保持原验证。保留原单次搜索、手势、页面指纹；不增加人工进入适配。存在已登记 replyRequestKey 或活动发送、资料页事务时不搜索。
- 新专项回归验证恢复时先搜索再定位头像、身份未确认时不采集样本/OCR、不推进检查点；原 M01-E 历史逆向及精确冻结保留。CI、APK 和设备回归本次提交后待实际验证；不宣称本地构建。

## L09 招呼入口方位连续性修复

- PP 基线 9118d4b5a52abff536317f96467f0348a9a39554，CI 46178880275 已全部成功。用户真机报告私聊配额完成后招呼入口搜索朝错误方向；已有位置被 MOVEMENT_UNPROVEN 降为 UNKNOWN，旧搜索默认向列表末尾。
- 现有位置 owner 区分实时方位与最近确认的搜索侧，弱观察或重排不抹掉侧向提示，可靠新观察覆盖；真实 VISIBLE 仅当前使用，跨普通列表 surface 或运行结束清理提示。UNKNOWN 无提示时先向列表顶部，原物理边界双样本、反向、租约、点击门禁、手势与发送逻辑保持。日志新增 observedPosition/searchPosition/hintSource。
- 原始冻结清单保留，精确逆向串接历史门禁；专项单测新增返回重排、旧侧保留、新方向覆盖、歧义、运行/页面隔离及原双向边界回归。新提交 CI 和真机待验证，不宣称本地构建。

- L09 CI 接续：PP 3107d86736d2e329679d6911b0361f6c13fff271 的 [46180475294](https://github.com/ttiaogou/FRDM/actions/runs/46180475294) 架构测试 260 项中 1 项失败，M02 直接校验 M01-E 时期 adapter 哈希未先逆向 L09；后续构建未执行。仅将该历史哈希断言接入现有精确 L09 inverse，并更新 R01 对应测试 pin；全部原 M02 逆向、现场身份/采集断言及变异拒绝保留。生产源码不变，新 CI 待验证。

## L09-B 招呼入口点击可靠性与恢复

- 基线 PP d40505ec658f1fd1f63ee18a181f61828b252c06，完整 CI 46180870257 success。真机 03:33:36.445 UNKNOWN_WRITE_HOLD，03:33:37.590 已预留入口点击，延迟中仍滚动，03:33:38.042 REJECTED；旧导航 reset 后被独立私聊路由接管。实际拒绝位于授权门禁还是平台未能由旧分类唯一证明。
- 复用导航 phase、原稳定采样间隔、原写入授权预检/最终授权、Android READY 与唯一 Gesture API；入口新鲜稳定证据、真实派发前精确目标复核、请求 ID 和代次终态、未派发不消耗冷却、实际完成/取消后核验源页面，暂时 UNKNOWN 只读恢复。仅入口期共享普通列表路由，非入口业务门禁不改。位置记忆与双向搜索控制器、物理边界算法、指纹及手势配置未改；暧昧/不完整入口证据等待而非滑过。新增联合导航/写权回归、业务路由回归、精确历史逆向。新 CI/APK/真机待核验。

## L10-A 私聊边界证据

- 17a443a049af28f3f0ac1056b1cf966d72fc99c8 完整 CI 46186752602 success。044721-403 seq879/886/888/892/902；当前视口 4 个 READ 私聊及末尾裁剪系统行，未记录向下搜索，后续直接顶部复核及 TRAVERSAL_EXHAUSTED。导出无集合总行数/方向字段，不能独立确认遗漏未读。
- 复用 OWN-09 现有 owner、collection evidence、定位和双快照；仅已知非完整顶部不得建立空扫描原点。无未读前缀时保留下方搜索义务；已确认物理边界后仍可从下至上返回，正常中间已读边界/已有未读处理路径保持；旧空检查点在已知部分顶部补证，保留业务账本。无新持久化字段。
- 新增六个业务组件测试，R08-C 旧逆向先精确复原原 owner，R00/R01 原清单、既有检测及 CI 配置保持。当前无本地 checkout 或本地 Gradle 验证，CI/APK/真机以实际结果为准。卡片及配额另批处理。

## L10-B 招呼入口卡片证据

- 第一批 PP 8684459c186310d154ee89900b3c0312f89e3238 完整 CI 46191671752 success，APK 均已上传，真机仍待验。044609-018 seq1121/1138/1146/1163/1164/1166：列表宿主→卡片后统一恢复只接受最终列表，形成只读等待；044721-403 seq970/971 同类。卡片现有目标策略及稳定性判定仍是唯一点击能力。
- 新增仅限原入口导航阶段的只读证据投影，复用已有精确 close_container/“列表”政策、当前窗口和原卡片 windowIdentity。入口过渡只读等待沿用原期限，不将宿主认作最终列表，不将卡片证据用于私聊到招呼跨任务接管。原列表 recovery fingerprint 和匹配算法保持。
- 同任务已有招呼恢复复用原 verifier 和两次新样本、Android READY、租约与恢复确认；确认前复查卡片证据，再续接原导航阶段，下一份新快照才允许原 adapter 安全点击。旧发送/草稿、外部窗口、无阶段证据均不准入；进程重建阶段丢失场景不扩展。新增四项 runtime 组合测试和精确历史逆向，未删除旧断言。完整 CI/APK 及真机结果以实际运行记录为准。

- L10-B CI 接续：9696598a85d82963efa12ad67ead3ad099240712 的 [46231646902](https://github.com/ttiaogou/FRDM/actions/runs/46231646902) 仅历史 R08-G 接口计数断言失败（43 vs 44）；APK/单测未执行。保留原 43 方法及精确逆向，显式要求唯一新增只读接口且默认 null，新增变异拒绝，R01 精确登记；生产代码不变。

## L10-C 两人配额与跨任务循环

- PP 8f838c9a828ef38353167fb78b2e3da70c650a91 完整 CI 46231850118 success。044609-018 seq251/955/1058 真实详情准入发送及返回无 PRIVATE COUNT；源码原配额准入明确排除 observedBusinessAdmitted。044721-403 seq520/815/817 招呼配额 1/2、2/2 及安全交接正常，seq847 private=null 后 seq902 私聊报告耗尽；前两批修复后真机未验。
- OWN-12 现有 quota 区分 slice 内稳定参与者与 run 内唯一收据；已 ready 收据禁止覆盖；既有 owner 与 runtime 调用链保留。独立验证的详情续接 AI 确认发送进入相同 pending→checkpoint ready→已确认列表计数；OCR、UNKNOWN、手动打开本身、恢复子事务本身均不计。缺平台身份的既有已准入行沿用稳定会话键，不作跨会话身份猜测。
- 发送控制未决不允许配额交接；非配额交接先处理已 ready 收据；满额的私聊通过真实招呼接管才退休旧 slice，部分信用在异常接管保留，原双任务检查点及租约安全门禁不变。新增四项 runtime/owner 测试，强化原详情端到端回归；精确逆向复原 L10-B/R07-G，未删旧断言。无新 owner/持久化契约；进程重启或未完成子事务不能从旧账本猜测 quota。完整 CI、APK 及真机结果以实际记录为准。

L10-003 CI 接续：PP 722d4401a7f1d06b0497f9f6456b4e28404be27c 的 CI 46233519568 架构与资源门禁、独立 OCR APK 成功，business 1022 项中 1 项失败（r04cObservedVisitPersistsExactRequestBeforeSharedDraftAndConfirmation，行 4142，配额预期 1 实际 0）。新增模拟返回 snapshot 的短 Activity 与真实行 WindowRef 完整 Activity 不同、snapshot 代次 3 与行代次 1 不同，违反原 Android READY/当前窗口一致性门禁；仅将 fixture Activity/行代次与同一返回窗口对齐并补失败日志，原计数、收据、去重断言保留。精确逆向及 R01 登记，生产代码与其他断言不变；新 CI/真机待验。

L10-003 第二次 CI 接续：PP 66aa463c06f9a8f3c1f2b5716fdca9d58c07a41d CI 46234163628 架构、Freedom/OCR APK、CodeQL success；business 1022 项中 1 项失败，r04c 同一断言。日志明确显示 RECEIPT_RETAINED、INBOX_RECOVERY_VERIFIED、Android READY/双快照/UI操作权通过，随后原启动工作区 RECOVERY_REVERIFY、INBOX_ALREADY_VISIBLE，测试仅直接调用 runFullInspection，没有执行 AiReplyStartupReadinessCoordinator 所有的两次 300ms 新鲜稳定采样任务。修正测试驱动为实际执行既有 FakeScheduler 回调，新增恢复后仍 0/收据 ready、第二份稳定证据后仍 0、三份确认先于计数的断言；原计数及去重断言均保留，生产源码、门禁、参数不变。新 CI/真机待验；L10-003 VERIFY_PENDING。

L10-001/002/003 与消息拦截真机正向验收（2026-11-29）：PP 工程基线 61e8908b13c85ba21094568ba6033fb0084f292f，CI 46235033517 完整 success。用户确认两份正常运行：150454-430（私聊 2→招呼 2→私聊 2→再进入招呼列表；含一次视觉延期不计配额），150757-156（文本发送→消息拦截，拒绝/取消后自主恢复→开关 ON→原聊天→列表→1/2）。建立 [永久行为基线](DEVICE-ACCEPTED-BEHAVIOR-20261129.md)，按真实事件序号和测试映射固化，强化真实 runtime 多轮计数/转交轨迹，新增拦截 policy/操作权与拦截-only runtime/账本/返回配额组合测试；全部旧断言、生产源码、CI 及规则原文保留。原始 ZIP 不入库。设备 APK SHA 未记录，未覆盖实际 Android 完整重放或历史所有异常分支；保留各原问题 VERIFY_PENDING 的其余待验边界，不能以本次成功抹除历史限制。新测试 CI 待验。

## BGP-01 首批业务回归保护治理规范（2026-11-29）

- 施工前确认仓库 `ttiaogou/FRDM`、唯一授权分支 `PP`，reviewed HEAD `1613509325f600bb40f69bb33d3b550ee1245055`、tree `4a2afc550c52c22802afb1045fa0ffb903c0d4ee`；通过 GitHub 远端 tree 及 commits 审计，本轮无本地 checkout，不能声称已执行本地 `git status`。
- 实际审计现行 AGENTS §0/导航、按需规则、统一无障碍入口、RunSessionCoordinator/PageObservationCoordinator、业务 owner、既有 R02 测试和 2026-11-29 用户验收基线；未改运行时链路。
- 新增 `docs/audits/BUSINESS-REGRESSION-PROTECTION-POLICY.md`，在 `README.md` 接入施工阅读导航，更新本检查点；`AGENTS.md` 保持原精确冻结字节不变，不修改旧验收轨迹、测试、手势、业务算法、页面指纹、安全断言或 CI 配置。
- 已识别的门禁风险：`build-freedom-apk` 当前只依赖 `arch-guard`，未串行依赖 `test`，因此单测失败仍可能上传 APK；本批仅记载，留待明确的门禁建设批处理，禁止宣称已修好。
- 首次 CI `46238222781` 的架构 job 因新增 AGENTS 导航违反原 R01/G01-E 的字节精确保护而失败（2 项）；本次接续恢复 AGENTS 原 blob 并改在 README 导航，不修改测试/哈希规则，不降级断言。最终 CI、APK 和真机结果须在接续提交后另核实。2026-11-29 的验收来源与测试映射仍以既有 `DEVICE-ACCEPTED-BEHAVIOR-20261129.md` 为准；设备 APK SHA 未知不伪报。

### BGP-01 授权入口迁移

- 用户明确批准由 AGENTS.md 唯一施工入口强制接入，撤销 README 新增入口；前次完整 CI 46238396833 已通过。
- 施工前 HEAD 2c12f8f2a7247fe7bb0e8c30a0f67a5513a52d71；原 AGENTS 9563 bytes / edb31ea66ae4ff5f6fd8aea0dd3b347c7cf8352f 保持完整前缀；新全文 10337 bytes / 7f6ab1cfbc5f5b54de2c8c4e0e2dd1638774bcdd。R01 原清单不变，精确迁移及反向测试保留，新增截断旧前缀的拒绝验证。
- 仅修改入口、规范引用、检查点及对应冻结测试；不改生产代码、原验收证据或 CI 配置。新 CI 与 APK 待实际核验。


## AI 运行观测系统 D01-A — 2026-11-29 新专项审计

- **基线**：`ttiaogou/FRDM` / `PP`，施工前 HEAD `24fdac0ea63f5b4d1790c167cb1c1c62f91b60a4`，tree `a989f838a26506e2a4fe081618cfceb9317e7073`（GitHub recursive tree，未截断）；与历史节点导出 D01-A～F 不混淆。
- **当前任务/范围**：全仓采集、日志、诊断和异常入口的静态正反链路/owner/线程/资源/读写审计，整理 [专项报告](FRDM-PP-AI-OBS-D01-A-ENTRY-AUDIT.md)，在 AUDIT_REGISTER 追加 AIOBS-001～012；不改变任何生产、测试、手势、页面指纹、预算和现有架构。OWN-01/05/14/28/29/30/31/32 职责未改变，故职责表不作无证据重写。
- **已确认现状**：统一事件入口、channel 合并、Android Gateway 有界节点、截图 coordinator、业务样本、单 writer JSONL/多 lane/近期 ring/异常前后文/恢复事务/页面异常节点、历史保护与唯一综合导出均已实现；不重复搭建 manager。
- **候选/缺口**：channel 间读取复用、普通树 JSON/TXT/XML 多格式带来的写入成本、缺少双层关键/高频 ring、跨来源 observation 因果 ID、异常现场相位标注、队列满时证据完整性、各源总盘预算、线程耗时和隐私；均以报告的 CONFIRMED_SOURCE/CANDIDATE 划界。
- **回归保护**：现有 AGENTS §0、BGP-01、用户 2026-11-29 正向业务行为基线完整保留；不修改任何生产/测试/CI，未执行 Android 真机或长跑。
- **工作区核查**：GitHub API 读取 PP tree/远端 diff；**未执行本地 checkout/status**，因此不声称已验证本地工作区 clean。
- **下一阶段**：D01-B typed event contract，须经单独任务授权、按 R00/R01/业务测试进行回归；D01-C 因果 ID，D01-D 读取资源治理，D01-E ring/写入治理，均未实施。
- **本轮验证状态**：文档提交后按实际 GitHub Actions HEAD 更新口头交付；不为记录自引用 SHA 或 CI 未完成而再次修改文件触发循环。

## AI 运行观测系统 D01-B / B1 — 2026-11-29

- **安全基线**：仓库 `ttiaogou/FRDM`，授权分支 `PP`，施工前 HEAD `cdef1e4cc3b4085d99e70edbd8a6ddb48ea71a91`，tree `26a1cf7722751e473b90c50c3dfb1ad549e34e72`；GitHub API 直接提交，不使用本地 checkout，故本地 `git status` 未运行。
- **任务边界**：B1 仅统一现有 `RunDiagnosticEvent` 的 JSONL v2 事件字段名称/顺序和协议版本常量，属于现有 core 模型与 data codec 职责，不新增诊断入口、owner、业务/手势/页面操作；不提前施工 B2 内部事件转换、B3～B6、D01-C/D/E。
- **现状/兼容**：旧 codec 使用 `schemaVersion=2` 与 28 个固定 JSON 键；解码历史字段名并保留老的默认值、`LEGACY_INFERRED`/明确声明的 `PRODUCER_DECLARED`；`errorDetail` 仍独立预算持久化。只将 codec 原键引用换成 `RunDiagnosticEventSchema` 常量；输出字段顺序、值、null、脱敏和预算行为保持原状。
- **永久检测**：新增 core JUnit `RunDiagnosticEventSchemaTest` 保护 v2 28 字段、版本及声明级别/legacy provenance；新增 Python `test_pp_d01b1_diagnostic_event_schema.py` 证明 v2 编解码器/模型精确 SHA 及逆向。R00/R01 以原历史 SHA 为前驱新增精确后继 SHA；R08-E 原先的回退和故障注入断言保留，先逆向撤销 B1 替换再验证旧 R08 源码。
- **文件审查**：仅 core 模型、data codec、三项既有冻结回归、两项新增回归及本检查点；零删除，无业务、Android Service、Task/UI、持久存储预算、工作流配置变更。D01-A 的 AIOBS-001～012 与旧 D01-013/014、R09G 候选保留。
- **验证待填**：远端比较提交 diff、架构和全部 JUnit/CodeQL/Freedom+OCR APK 以本轮实际 Actions 结果核实；此静态记录不将尚未完成的 CI 或真机验收写为 PASS。下一步 B2 须独立授权。

## AI 运行观测系统 D01-B / B2–B6 — 2026-11-29

- **已核实分支/基线**：`ttiaogou/FRDM` 的 `PP`，HEAD `30a7e9d005b3c804de77d23b74a394aab8673a04`，tree `0031256688590b963ff40e56ec3bea7a7935e05e`；B1 完整 CI [46241703726](https://github.com/ttiaogou/FRDM/actions/runs/46241703726) success（架构、单测、CodeQL、Freedom/OCR APK）。仅通过远端 GitHub API 施工；本地 checkout/status 不适用，必须在交付时核实远端 diff/HEAD。
- **现行架构/作用域**：遵守 AGENTS 第 0 节、01/02/03/10、BGP-01、用户真机两人配额/招呼交替及拦截自动恢复黄金证据；`RunDiagnosticsManager` 继续为唯一事件转换/写入/生命周期 owner，`RunDiagnosticsPort` 契约与统一无障碍入口不动。不新增任何日志/事件 manager、状态机或调度通道。
- **B2 生产收敛**：原 `recordInput()` 与 `recordStructured()` 分别物化 `RunDiagnosticInput.toEvent()`，现改为同一 `recordTypedInput()` 完成当前 run 校验、单一序号分配、时钟取值、`toEvent()`、`recordInternal()`。双方保持原 `@Synchronized` 保护；`recordInput` 仍仅允许非 ERROR/FATAL 普通去重；`recordStructured` 仍仅允许 `result=DEDUPLICATED` 去重。
- **B3/B4 兼容**：`RunDiagnosticInput` 原有 `PRODUCER_DECLARED` 的 level 不从 message 二次推断；旧文本 `recordLog → RunLogBudgetPolicy.toEvent` 保留 `LEGACY_INFERRED`；JSONL v2 codec 保持 B1 完整源 hash `9e4d4c49d47295442956b206010327c3d5db234c`；独立 `errorDetail` 脱敏、字节配额及异步保存路径不变。无消息正文扩展采集、预算/写入语义变更。
- **B5 回归与旧保护**：新增 core JUnit 覆盖 INFO 包含“失败=0”、WARN/ERROR 与文字无关、ID/代次、脱敏、legacy 级别来源；新增架构测试严格逆向 B2 两处改动至旧 manager SHA，并验证 codec/legacy policy 原 SHA、原去重/异常存储/事件级别规则。R10-B 先严格逆向 B2 再运行原行级历史逆向；R00/R01 精确递进登记，历史断言保留。无测试删除/门禁豁免。
- **施工范围及待验**：仅 `RunDiagnosticsManager`、R10-B/R00/R01 保护、两项新增测试及本检查点；零删除。不提前执行 D01-C 因果字段、D01-D 读取共享或 D01-E 双层缓冲。CI 与 APK 必须以本轮 Actions 全部作业最终结果为准，真机/长期性能未在本轮运行。原 AIOBS-001～012 等候选不关闭。

## D02-A～F AI 异常证据索引增量实施 — 2026-11-29

- **施工确认**：仓库 `ttiaogou/FRDM`，仅授权 `PP`，基线 HEAD `f5a56b0e86a773e47192ea4cb63b343eece7c319`，tree `07acdcdb51f522888caa3fdf60de5b6cf1a62833`。GitHub API 远端提交，不宣称本地 git status clean；提交后以实际 HEAD/diff/CI 复核。
- **架构审计**：现有 OWN-01 无障碍回调只进 forwarder/pipeline/统一入口；OWN-30 的 RunDiagnosticsManager 是唯一诊断 owner，RunIncidentEvidencePolicy/RunIncidentEvidenceStore 已有旧警告过滤、最多 32 个 incident、30 秒前后文、独立 16 份节点异常证据、事务状态/合并、异常历史保留。SessionSampleArchiveManager 的原综合 ZIP 会递归复制已封存 diagnostics 目录；无需新 ZIP owner。
- **D02-A**：新增 core 的只读 `RunIncidentClassificationPolicy`，显式区分 NORMAL/RETRYABLE/CONTINUOUS_FAILURE/UNKNOWN/SEVERE/CRASH 以及取证级别；分类与实际业务恢复隔离，不改变既有 `triggerLevel()`、租约、退避或任务状态。
- **D02-B/D**：沿用已有 BEFORE/TRIGGER/AFTER 时间线、30 秒硬上限、事务首证/最新证/状态、重复签名与容量拒绝；封存时附加 AI 只读索引，业务线程不生成 ZIP。运行异常恢复时只整理可读的已有证据，缺失不伪造。
- **D02-C**：沿用现有结构化节点 JSON，追加摘要/带层级精简树/预算内原全树；新增采集时间、窗口/代次、回放阶段、时延、来源/关联状态。只有相同 task、window、generation 且时间窗内的证据才附 incidentId。没有真正 OCR/截图原件对应证明时一律 MISSING_NO_VERIFIED_LINK，不声称已经关联。observationId 为标明 DERIVED 的本地结构键，不是假装真实生产者 ID。
- **D02-E/F**：新增只读 `RunIncidentAiExport`，运行封存及上一进程中断恢复后生成 `ai_evidence/README_AI.md`、`manifest.json`、`environment.json`、`configuration.json`、`run_summary.json`、`incident_index.jsonl`、`timeline.jsonl`、`resource_metrics.jsonl`，在现有 incident 目录生成 `incident.json`、`decision_trace.jsonl`、`recovery_result.json`、`evidence.json`。仅索引既有 JSONL/JSON 证据，不复写大体积聊天/截图内容；任务/时间/运行/异常 filter 由只读 Selection 表达。没有生产者明确提供的决策规则、预期/下一动作，标记 NOT_EMITTED_BY_PRODUCER，不假造业务决策。新增内容仍由现有综合 ZIP 导出而非新入口。
- **验证与已知差距**：新增只读分类/core JUnit、选择器/app JUnit 和严格历史源码逆向/架构测试；原 R00/R01/R08-E/R10-B/D01-B2 逐级严格恢复，不删除/放宽旧保护。未改变原页面指纹、手势算法/节律、配额、消息拦截、未知恢复或既有 JSONL v2。尚未接入生产者宣告的 observationId/decisionRule/expectedResult/nextAction 或截图/OCR 的真实关联，不能将缺证据视为已采集；按原 AIOBS-004/005/010 保留候选，端到端真机复验未进行。CI/APK 结果以实际 Actions 终态为准，文档不预写 PASS。

## D02-R1～R6 收敛实施检查点 — 2026-11-29

- **分支安全**：本轮仅对 `ttiaogou/FRDM` 的 `PP` 分支施工，基线 HEAD `432d74d3d2c9dd39e48527ab48d8016a3259c169`，tree `419168da901fb363aae26335d79ab26d10cdd7e5`；没有本地 checkout，不宣称本地工作区清洁，最后使用 GitHub 远端 HEAD/diff/CIs 复核。
- **AGENTS 与边界**：沿用现有统一无障碍事件入口、诊断唯一 owner、原任务/页面/手势操作权及业务恢复状态机；不添加第二事件队列或第二调度器；黄金真机 BGP-01 配额、招呼、私聊交替保护不修改。源码文件与历史测试零删除。
- **R1**：`RunIncidentEvidenceStore.observe` 原 FIFO 写者上实时计算生产者事件类型、连续相同签名警告次数；按明确成功/恢复事件、不同签名或窗口过期重置。保留 `RunIncidentEvidencePolicy.triggerLevel` 原触发硬规则，UNKNOWN 优先于 ERROR 的证据分类；`capture.json` 附加 `diagnosticKind/captureTier/consecutiveFailures`，等级不改变业务恢复。
- **R2**：为现有开放异常窗口增加同一 `finishScheduler` 上的单一到期计划，实际封存仍回到原诊断 FIFO writer；窗口无后续事件也会结束。运行结束取消计时任务；原前文、触发与后文的预算、恢复证明和独立事务不变。
- **R3**：原聊天 OCR 生产者在既有截图回调及实际 OCR 回调上提供同一批次的 SHA256 不可逆标识；已有 sample 存储仅记录受限 basename，不复制图像或文字。事件走原 `RunDiagnosticsPort.recordInput`，源证据明确 `OCR_BATCH_HASH`。节点树仍为无文本 v1 JSON，观察 ID 为另一只读快照派生标识且标注 `DERIVED`，相同任务/窗口/代次/30 秒内才绑定 incident。按实际时间区分 AT_TRIGGER/POST_TRIGGER；缺乏真实关联的资料保持 MISSING，不允许以同窗口强行合并不同来源。原真实 OCR、截图算法、节奏、遮挡租约不变。
- **R4**：同签名异常继续在原 incident 目录累计，严重程度或连续失败升级写入预算内 `change_evidence.json`，最多一次同结构节点补采机会，仍受 16 份/128KiB 总预算约束。独立风暴容量不放宽。
- **R5**：在现有私聊未读证据不足和边缘未读阻断两个真实业务决策分支写入只读 `EVIDENCE_STATE_DECISION`；原决策、退避、缓存动作完全不动。AI 轨迹优先采用源头明确的 rule/expected/next，其他旧事件仍显示 `NOT_EMITTED_BY_PRODUCER`；因此本轮不代表所有业务状态机分支均已覆盖。
- **R6**：标准 AI JSON/JSONL 文件继续由原 `RunIncidentAiExport` 产生，并增加源文件 SHA256、被省略与无法解析的行数、真实 OCR/截图生产者回调引用及决策轨迹 meta。筛选调用 `writeSelectedRun` 必须向源运行目录外的目标目录输出，不会重写已封存运行；原综合 ZIP 不做新的业务权限授权。一个截图 basename 不等于已验证 ZIP 附件：标识中明确来源与存储位置。
- **验收局限**：缺少真机人工场景、完整跨所有状态机决策点的覆盖、真实 Node/截图库统一原生产者 observationId（节点源会清楚标 DERIVED）、POST_RECOVERY 现场全模态捕获和独立多条件 ZIP 的端到端样本。上述能力不可从编译/CI 通过推断为已满足原要求。需按 CI 实际结果列出未覆盖项，不得提前标为完全 PASS。

### D02-R6 多条件筛选回归复核

- PP 初始审计基线为 `991ed9e0d5066dcbda01cdb27f7089acaf1102e3`，交付基线已快进至 `93df5fc2357c846b364fc902650dc84f63e38de2`。既有 D02-R 生命周期、取证、决策和导出代码已在远端提交。
- 在既有导出测试中加入运行、时间、任务和异常的组合筛选，验证事件引用指向源文件，且封存目录内容逐字节保持一致。覆盖范围为筛选索引生成器，独立 ZIP 产出、真实多模态四阶段证据和 Android 真机验收仍待核验。本提交 CI 以对应 Actions 终态为准。
- 本地完整回归暴露 Android JVM 桩未实现 `org.json.JSONObject.put`，新增测试专用 JSON 实现后 D02-R 导出与生命周期专项 6 项通过。R00 校验精确登记构建配置旧、新哈希，生产依赖与既有断言保留。

### D02-R3/R5 导出证据复核

- PP 基线 `611fc0a1cf1b22d247c819dfc171509e9bf64159`。截图与 OCR 关联同时验证时间线关系和生产者批次。决策导出保留源事件类型、事件 ID、追踪 ID 和动作 ID，缺失字段保留为空。新增错批次及动作身份回归，保留原有历史逆向验证。
- 节点、截图和 OCR 同源采集、恢复后现场、无动作 ID 的分支及独立筛选 ZIP 仍待完成。完整 CI 以本次 Actions 终态为准，Android 真机未运行。

### D02-R3 恢复后节点证据分期

- PP 基线 `62475839321de096b7e7ea8e528a2009cc3f1c62`。已有节点快照仅在匹配既有任务、窗口、代次和异常时间窗，并严格晚于同事务的明确恢复终态时标为 `POST_RECOVERY`。恢复前后的相同结构各保留一份，继续使用原证据容量和历史逆向验证。
- 仅处理已有节点快照。自动触发恢复后截图与 OCR、三种证据的生产者级同源关联及 Android 真机验收仍待完成。

### D02-R3 截图回调来源核验

- PP 基线 `6d3a66eb3b8ebce5da29a72ae04ca7e9e3b074e2`。导出仅关联同批次、序号更早且捕获成功的唯一截图回调。候选缺失或重复时明确标记。附件文件名仅证明存在引用；在解包核验前不声明附件存在。
- 新增部分 OCR 失败、重复截图及迟到截图的回归。观察入口统一 ID、恢复后自动采集、真实附件核验和真机验收仍未完成。


### D02-C1 事务连续失败计数隔离（部分实施）

- PP 基线 `892574e49d4a6d80f4220b76d1ccb855fcf73ac4`。现有诊断 FIFO writer 内以明确 TransactionKey 独立记录有界连续失败计数，仅同事务明确终态清理；缺少可信事务身份的事件不累加。既有异常触发、业务恢复、窗口/手势门禁及采集预算不变。
- 增加交替事务、无关成功及真实恢复终态回归；保留精确历史逆向和冻结门禁。统一源头 observationId/incidentId、分类驱动实际取证及完整集成验收尚未实施；新 CI 待验证，真机未运行。

## BGP-02 复核记录

- 前一检查点字段（保留历史事实，不作为当前施工授权）：
- reviewedHead：61e8908b13c85ba21094568ba6033fb0084f292f
- reviewedTree：d92dd3689a74472066c04ff47b5c87eacfba9105
- 已验收工程基线：PP 61e8908b13c85ba21094568ba6033fb0084f292f；[完整 CI 46235033517](https://github.com/ttiaogou/FRDM/actions/runs/46235033517) completed/success
- 当前任务：2026-11-29 用户真机正向验收永久回归保护
- 当前状态：三批工程 CI 全通过；用户确认两份正常真机行为；永久回归新增测试 CI 待验
- 验证策略：既有保护全部保留；固定用户验收的业务结果与真实事件顺序；真实 runtime、账本、配额/租约、拦截策略和平台反馈组合测试；精确历史逆向和 R01 固化
- 台账：40 项：RETAINED 3、CANDIDATE 6、OPEN 1、LIMITATION 1、DEFERRED 1、CLOSED 8、VERIFY_PENDING 20
- 改动范围：仅 runtime 测试增量、新拦截策略与操作权组合测试、R01/L09-B 精确保护、用户验收契约及治理记录；生产源码/手势/页面指纹/安全门禁不变
- 下一阶段：核验新增回归完整 CI；未来每次相关改动须通过固定行为回归及相应真机复测，不重录预期
- 本次复核实际读取统一入口、Forwarder、Pipeline、PageObservationCoordinator、TaskCoordinator、UiOperationOwnershipCoordinator、RunSessionCoordinator、CompositionRoot 的相关源码及治理三表。无生产职责变更，不刷职责表；FRZ-001/002 已登记。
- 本地网络无法解析 GitHub，采用远端固定 tree/compare 施工；本地 Gradle 与真机未运行，CI 状态以实际 Actions 为准。

## BGP-03 复核记录

- 前一检查点字段保留：
- reviewedHead：f7bed00179aef8091e6794c9d40ca65507cd6fc1
- reviewedTree：0070db9ebe28d0b0fe682d8697a859f474c8461d
- 已验收工程基线：PP f7bed00179aef8091e6794c9d40ca65507cd6fc1；[完整 CI 46255846854](https://github.com/ttiaogou/FRDM/actions/runs/46255846854) completed/success
- 当前任务：BGP-02 冻结与施工文档适用范围复核
- 当前状态：规范澄清、原指纹和有效断言保留；当前提交 CI 待验；FRZ-001 机器门禁替代未完成
- 验证策略：精确保留 AGENTS 历史前缀、完整新指纹及原 R01 断言；现有生产文件、规则分片、测试与构建保护不变
- 台账：54 项：RETAINED 3、CANDIDATE 16、OPEN 4、LIMITATION 1、DEFERRED 1、CLOSED 8、VERIFY_PENDING 21
- 改动范围：仅 AGENTS、业务保护规范、R00/R01 历史适用说明、治理记录及 R01 文档精确迁移；不改生产源码或业务测试
- 下一阶段：核验当前提交完整 CI；对冻结维护负担逐项补足等价行为证据后迁移，不降低验证能力
- 远端 PP 97e1c043961db60d8638ae3b1d4b677092cbedac 完整 CI 46259778074 成功。现有生产、Kotlin 回归、原始清单及手势、安全逻辑未修改。本地网络无法解析 GitHub，未本地 Gradle 或设备验证；新 CI 待验。

## BGP-04 复核记录

- 上一轮 PP 96f7c87b5aa6b963798a17339b20ca17fed1d0ef CI 46262272694 的 architecture gate 已通过，OCR job 通过；Unit tests and reports 失败于 ArchitectureBoundaryTest.ciRunsTheArchitectureGateBeforeAndroidBuild，旧正则仅接受单个 needs，现修正为依赖集合并要求全部验证 job。账本映射按实际报告类名修正。
- 历史精确比对方法保留但不参与正常发现；不删除生产/真实业务回归，不更改运行逻辑。当前提交完整 CI/APK 与设备验收尚待实际核验。

## AI 运行观测与异常证据系统三批闭环验收 — 2026-11-29

- 当前验收基线：`ttiaogou/FRDM` / `PP` / `fe8a580f3f2ef00bd73de915fc8ef15b84ac8894`。
- 三批核心施工已完成：观测上下文与证据元数据、异常签名/分类/incident 生命周期/资源计量、统一 AI 导出协议。
- 唯一用户导出链路为 `showCollectionExportActions()` → `beginSessionSampleExport()` → `SessionSampleArchiveManager.createExportBundle()`；运行封存生成 `ai_evidence` 的 `RunIncidentAiExport` 不构成第二个用户导出接口。
- CI 证据：Freedom CI [46275570577](https://github.com/ttiaogou/FRDM/actions/runs/46275570577) success；Source TXT [46275570550](https://github.com/ttiaogou/FRDM/actions/runs/46275570550) success；架构/资源、全模块单测、CodeQL、Freedom debug/shrink-only/OCR APK 及签名检查全部 success。
- 真机证据：用户提供的最新 PP 构建 ZIP 已核验 `diagnostics/<runId>/ai_evidence`，协议为 `FRDM_AI_INCIDENT_EVIDENCE` v2；16 条 incident 索引全部有有效路径，manifest 哈希/大小全部匹配，394 条事件和 47 份节点树采集，节点树/截图/归档写入失败均为 0。
- 当前结论：施工文档定义的 AI 运行观测与异常证据三批核心目标可正式验收完成。历史 D01/D02 中的阶段性“待验”文字保留为历史记录，本节为当前闭环状态；不关闭其他业务专项或 R09-F 独立设备清单。
- 详细证据：[三批验收报告](FRDM-PP-AI-OBS-THREE-BATCH-ACCEPTANCE.md)。

## BGP-04 业务能力保护复审检查点（2026-11-29）

- reviewedHead：e8baa0d1421a0152d73061bb758ba1876f6d0b68
- reviewedTree：532a453c47db48b416878a6d907c0658a43f14cb
- 用户确认的目标：保护业务运行能力而非代码实现；正常步骤、恢复和续接保持正确，允许等价实现演进，真实业务退化阻断交付。
- 审计结论及后续事项见 [持续审计台账](AUDIT_REGISTER.md) 的 BGP-04 业务能力保护复审；复用 FRZ-001/002，新增 BGP-AUD-001～003。主要历史冻结退出正常发现，业务结果门禁及主 APK 验证依赖已接入；未穷尽其余架构检查及真实业务覆盖。
- 验证：源码导出 46279145470 success；Freedom CI 46279145478 查询时 in_progress。无本地 checkout/Gradle 或真机复测。
- 本次仅更新两份治理记录，无生产、测试、规范、CI 或职责变更；下一步按用户授权审计真实业务回归有效性，不新增冻结、审批层或重复台账。


## 第一批：聊天绑定与业务导航连续性（2026-11-29）

- reviewedHead：1bcc7795ebb8202799b1ff0e159e363f51c7046b
- reviewedTree：ed0b436c1877ef7e9f1f56494485dec4564fd946
- 任务：修复 GREET-BIND-001；初始绑定未就绪的过渡详情不覆盖已确认导航来源，只读保留来源且退役旧定位；无绑定的区域刷新回到现有全量观察。新鲜快照继续走原独立身份/标题/窗口/租约/DETAIL_READY 与屏幕外门禁。
- 生产变更仅 AiReplyObservationRuntime；原业务状态 owner、页面指纹、手势、发送、配额、持久化与恢复期限不变。新增正负向组合测试并关联现行结果证据；更新台账和本检查点，无新增或删除文件。
- 验证：静态差异复核；无本地 Gradle/完整 checkout，CI 待实际结果，设备复测 NOT_RUN。未满足必需回归及设备验证前不宣称 APK 正式验收。
- 遗留：跨任务恢复标识隔离与异常证据预算/闭环（后续两批）；无已证明可直接删除的旧代码。详见 AUDIT_REGISTER.md GREET-BIND-001。


## 第二批：跨任务恢复上下文隔离（2026-11-29）

- reviewedHead：d137be6efa663f3a8a129d865349a608628d55fd
- reviewedTree：7808c2be89052eff176cd7ac6beab8585f148f3d
- 第一批原 CI 46280912903 cancelled；最新基线 Freedom CI 46286011693 五个 job success，仍需第一批设备复测。
- REC-ISOLATION-001：已验证成功恢复关闭后退役分发器/状态机身份；无激活的旧显式事件拒绝，按当前 task/run/checkpoint 关联重试，旧私聊延迟回调隔离。保留尚未完成的跨任务挂起检查点及 manager lane；不改手势、页面指纹、配额、持久化或恢复参数。
- 新增三项实际组件/runtime 回归并纳入现有业务结果门禁；生产变更 RecoveryEventDispatcher、AiReplyObservationRuntime。静态差异复核，完整 CI 待验；本地 Gradle 未执行、设备 NOT_RUN。
- 第三批异常证据预算及恢复关联另处理；不关闭真实设备验收缺口。详见 AUDIT_REGISTER.md REC-ISOLATION-001。

- 第二批 CI 接续基线：`aa004ab557a3818fac875fb8639a71ea4307cdda`（tree `13ed2c59654709fe9e976cf9acd347bf3d650234`）；46286911275 架构 159/160，唯一失败为 P6 accepted 身份赋值表达式匹配。仅等价调整 RecoveryEventDispatcher 的接受后赋值与完成清理顺序，保持第二批生命周期、旧事件拒绝与检查点保护；不修改检测、测试或 CI。源码导出 46286911273 success；新 CI 待验，设备 NOT_RUN。


## 第三批：异常取证与恢复结果闭环（2026-11-29）

- reviewedHead：8127168f0512c7b8710d1ca06e881aa3cfd552ee
- reviewedTree：3d04549aa6b6107d2ce3f44382c1f64ae2c1472b
- OBS-CLOSURE-001/002：精确正常里程碑分类、无键告警配额隔离、精确终态证据导出关联及连续失败分类；保留现有容量上限、任务恢复与唯一导出接口。
- 第二批修复 CI 46287365781 初查架构/单测/Freedom APK/OCR APK success，CodeQL in_progress；不提前标完整 CI 成功。第三批新增3项实际回归，纳入原业务结果映射；静态差异复核，完整 CI 待验，设备 NOT_RUN。
- 原包 15 个未确认 incident 不等于 15 次业务失败。无精确证据不猜测，仍存在有限预算、未关联历史日志及真机复测缺口。详见 AUDIT_REGISTER.md OBS-CLOSURE-001/002。

- 第三批 CI 接续：reviewedHead `9b70cd711f53eebf02a40f4f0cfe8a8e15c58110`，reviewedTree `0b27d446c21e7df9e45407503f5526158efe816f`；46288373019 单测两项失败，按 OBS-CLOSURE-001/002 修正精确正常事件判定顺序及补封存测试 fixture；不修改业务、容量、恢复关联、生产导出门禁、CI 或断言。新 CI 待验，本地 Gradle/设备 NOT_RUN。


## 全业务链集中施工第一批：正向识别与读取准入闭环

- reviewedHead: `1522f74d020efd08296bbae9758d9991fc22c9c9`
- reviewedTree: `13d7e6d5afd727278f087cf4c37055fab3ce61a1`
- 基线完整 CI 46289072893 success；范围 FULL-01/02/04/06，使用原有 classifier、batch suffix 证明、runtime、read coordinator、恢复调度与日志入口。新增四项脱敏结构/有效序列/私聊招呼组合回归，纳入原结果映射；不变更 owner，不新增或删除文件，不改手势、指纹、发送、配额、CI 或断言。
- 本地完整 Gradle 未执行，CI 和设备待验；先确认正向正文/媒体保护、未确认行拒绝、结构变化后恢复 OCR 与草稿、未产生虚假配额或返回。FULL-03/05/07/08、FULL-09 后续独立处理。


## 全业务链集中施工第二批：OCR恢复续接、任务生命周期与异步回调隔离

- reviewedHead: `627e651183ef5c5e54d90db58541cfee06ca61d6`; reviewedTree: `4fc845dd2dd19301892289d1010ab72716410af9`; baseline Freedom CI 46294707116 success。
- 范围 FULL-03/05/07。OCR timeout 连接隔离仅在唯一 winning callback 执行；用户停止收尾进程级未决恢复 lane 并记录 INTERRUPTED；旧调度回调的共享句柄清理受 visit/代次/调度令牌约束。
- 修改既有业务/Android 文件、已有 Kotlin 回归文件及两份治理记录。无新文件、无删除、无架构 owner、无指纹/手势/时间参数/安全断言更改。观测沿用原统一诊断。
- 本地 Android Gradle 与真机 NOT_RUN；完整 CI/APK 以及二次 Git diff 以实际运行结果为准，未验证不得关闭 FULL-03/05/07。第三批 FULL-08/09 独立保留。


## FULL-10 第一缺口：合法模型无发送终态完整交接

- 仓库/授权分支 `ttiaogou/FRDM` / `PP`；reviewedHead `ab9bbecd15b6c25c77a41c4646534e7bfffe8aa3`，reviewedTree `c0c0f3a3521f29a6b5b0061cf095e4dfb2468cb9`。
- 阅读 AGENTS.md、§0、02/03/04/09/10、职责表、业务保护规范与已验收真机契约。根因：合法 WAIT/DO_NOT_REPLY 仅为私聊保存终态，未把招呼合法无发送事实交给现有业务 Runtime。
- 本次只改草稿协调器的统一终态产生、现有 Runtime 的同一任务/visit/窗口/租约异步接收与只读观察唤醒、composition 接线、既有 Kotlin 回归测试与两份台账；不改变招呼的最终安全返回消费者（FULL-12 留后续）。
- 无新增/删除文件；无新状态 owner；观测复用原日志入口，不采集消息正文。CI/测试与设备结论必须依实际执行更新，真机 NOT_RUN；未通过前不标 CLOSED。

## 第一批：全仓测试与 CI 审计（2026-11-30）

- 仓库/授权分支：`ttiaogou/FRDM` / `PP`；审计基线 `8e09ac747cc812bb3c92ce15fb9d194a20ea8d6a`；本地工作区初始干净。
- 本批只读审计测试文件、业务结果映射、真实调用链、CI 依赖和三份用户提供的正常运行归档；不修改生产代码、测试实现、手势、算法、安全断言、页面指纹或 CI 工作流。
- 盘点结果：365 个受控测试/架构文件；292 个 `src/test` 文件；73 个 Python 架构测试文件；1,782 个 Kotlin `@Test` 方法；161 个 Python unittest 方法。
- `business_capability_evidence.json` 当前为 13 个 capability、11 个 trace suite、30 个 accepted case；`verify_business_results.py` 能验证报告执行/失败/跳过，但不能证明跨测试的业务因果顺序或真实端到端闭环。
- 本地验证：Python 架构测试 161 项通过（约 75.992 秒）；边界检查通过并报告 11 个 advisory；Gradle、Kotlin/Android 单测、APK 和真机本批 `NOT_RUN`，原因是本地无 Gradle/Gradle wrapper，真机不在本地环境。
- 远端基线结果：Freedom CI `46386117466` 和 Source TXT `46386117468` 均 success；不是本批提交产生的结果。
- 结论：下一批以私聊、收到招呼、浏览三条闭环建立唯一主测试入口；身份/OCR/回复/媒体/拦截/恢复作为闭环场景或共享安全边界处理。旧测试先备份隔离和归属审计，未经授权不删除或重建。
- 详细报告：[BUSINESS-REGRESSION-TEST-AUDIT-20261130.md](BUSINESS-REGRESSION-TEST-AUDIT-20261130.md)。


## 第二批：真机黄金闭环提炼与旧测试隔离（2026-11-30）

- 仓库/授权分支：`ttiaogou/FRDM` / `PP`；施工基线 `5454508c90b1f979e42287edfafca2d1ffcdf43b`；工作区初始干净。
- 本批只建立真机黄金行为契约和测试归属台账，不改生产代码、测试实现、CI、手势、算法、安全断言、页面指纹或默认配置。
- 三条唯一主闭环已登记：`G-PRIVATE` 私聊读取→处理→结果确认→计数→返回→继续；`G-GREETINGS` 私聊交接→招呼处理→计数→返回招呼→返回私聊→继续；`G-BROWSE` 对象读取→详情/动态→返回确认→游标推进→继续/恢复。
- 三份用户真机归档已按 SHA-256 绑定为黄金行为来源；不固定时间戳、坐标、窗口号、节点路径、节点数量、正文或模型输出，不把归档冒充 Android 端到端自动回放。
- 旧测试采用 Git 基线备份和维护归属隔离：保留文件、保留正常发现、保留断言；区分主闭环、共享安全、快速组件、历史/重复隔离候选，不在本批删除、移动、跳过或降级测试。
- 当前 `business_capability_evidence.json` 和结果验证器执行语义未改；下一阶段再确定每个方法的唯一 owner，并补充稳定里程碑及因果结果门禁。
- 详细台账：[BUSINESS-GOLDEN-CLOSURES-20261130.md](BUSINESS-GOLDEN-CLOSURES-20261130.md)。

## 检查点恢复与规范收敛记录（2026-12-01）

- 本次施工前基线：PP `c076b6a045bce409615866064f2a9b4d4a46d2fe`；通过 GitHub 授权接口操作，无本地工作区。
- `528a4c7` 写入后检查点无法按 UTF-8 读取；恢复其直接父提交 `ab2ba2bd668234eaf214581401e33273f3be140d` 中的正常正文（blob `22c6fcead0d9fd1c2a7caff88a40d2cbd03e7e67`），保留全部原记录。损坏版本仍可由 Git 历史追溯，具体写入根因及损坏版本独有内容尚未确证。
- 后续业务闭环建设、测试收敛与修复的实际提交记录见 [PP 历史](https://github.com/ttiaogou/FRDM/compare/ab2ba2bd668234eaf214581401e33273f3be140d...c076b6a045bce409615866064f2a9b4d4a46d2fe)；三条黄金入口及第三、四批建设记录见 [黄金闭环台账](BUSINESS-GOLDEN-CLOSURES-20261130.md)。不以提交说明冒充测试或设备验收。
- `c076b6a` 将业务回归保护规范收敛为五章，同步调整 AGENTS.md 与持续架构治理规范，未修改生产代码、测试或 CI。此前未能读取检查点，故在本次补记。
- 本次仅恢复检查点并在 AGENTS.md 增加写入后读回完整性验证要求；历史正文保持不变。提交及读回结果以实际 Git 记录为准，本次 CI 与真机验证未执行，不标 PASS。

## OCR 故障隔离与业务续接：六阶段集中施工（2026-12-02）

- 仓库/授权分支：`ttiaogou/FRDM` / `PP`；reviewedHead `bda304c3546fcc9bcd6cb96041df28f4611a4e38`，reviewedTree `480b178d38c7cc094a534091f0f5f2d155559926`。一次原子提交，非正式设备验收。
- 继承前五阶段累计补丁，逐一核对 22 个原文件全部补丁上下文。覆盖 Native 期限与硬退出、Binder 连接退休、已确认消息分段续接、故障证据关联。第六阶段缩短连接状态锁范围并阻止退休连接发布，适配 L10 源码门禁及退化注入，新增 OCR 插件实际单元测试文件。未删除文件、未更改 CI 工作流或另建业务状态 owner。
- 验证：六项插件测试在 Kotlin JVM 隔离环境（合同常量及 JUnit 注解 fixture）执行通过；L10 顺序门禁的等价 JS 检查 38 项、退化注入 21 项通过；连接锁源码检查通过。未执行完整 Python 架构套件、Android Gradle、APK 构建或真机；以本次提交实际 CI 为准，不标 PASS。
- 设备证据尚不能证明 ONNX 内部根因消除；目标窗口重建后的安全续接、窗口消失时故障瞬间节点树、设备休眠/调度延迟下的硬退出时间均待真实验证。真机应安装同一提交产出的主 APK 与 OCR APK，复测私聊分段、招呼交接、浏览闭环；异常恢复必须以实际故障证据与确认结果判断。CI 与设备验收前不宣称正式 APK 交付完成。

## OCR 六阶段集中施工：剩余证据保护复核（2026-12-02）

- 本轮授权分支 PP，基线 `faf18bdaeaf0ce7bfce2857a1fc909f1b96bb682`。基线 CI 46860204766 全部成功：173 项 Python 架构测试，实际 Gradle XML 12 套件共 50 项、0 失败/错误/跳过（含 OCR 插件 6 项、三条黄金闭环）；主 APK、OCR APK、CodeQL 及发布通过。源码 TXT 归档 46860205014 成功。基线 CI 不代表此次修改的 CI。
- R09G-G06 / FULL-03 / AIOBS-013 关联复核：仅复用聊天页面检查已经生成的无正文有界树；精确页面对象、运行/租约/窗口、时间和 OCR 批次关联，FIFO writer 单槽保留，沿原 page_nodes / AI 导出区分 LAST_KNOWN 与现场树，保留原 16/128 KiB 容量及一个现场树名额。修复 OCR 节点树跨运行代次关联缺口，导出再次核验原身份。不增加节点遍历、截图提供者、独立导出或业务状态所有者。
- 原有 RunDiagnosticsStabilityTest 增加精确来源、跨运行代次、独立现场/源树、迟到成功不改写失败、真实导出断言；私聊与招呼共用黄金用例补充空批次及同标题新窗口拒绝，原收据、未发送段、模型调用及发送次数断言保留。未修改生产发送策略或原安全断言；未新增或删除测试文件。提取并使用现有生产节点关联判定与 OCR 上下文匹配的 Kotlin JVM 隔离对照（依赖 fixture）：基线 9/12，候选 12/12；跨运行代次、源树早于触发、未来源树三项退化被拦截。不冒充完整 store/export 或 Android/JUnit 运行；新 CI 待验。
- 同一窗口恢复的现有回归通过；真正窗口重建后的安全正向续接仍 VERIFY_PENDING，不能仅凭同一标题重新绑定。Native 内部阻塞原因、实际设备调度超期、现场窗口消失时能否取证、重连及恢复至业务完成的完整因果链、真实 ZIP 证据完整性均 NOT_RUN/待真机。无可靠源树时明确缺失，不用旧树冒充现场。原台账编号保持待验，不关闭。

## 第七阶段 A 批动作消费者核查（PP 基线 a9c89e21）

| 业务动作 | 生产入口与请求归属 | 终态与业务推进证据 |
|---|---|---|
| 浏览弹窗、首页与动态导航、刷新 | AndroidAccountBrowseWorkflow；请求 ID、运行代次、浏览 epoch | 同步未派发与队列异步延期退还相应预留次数一次；完成后重新观察弹窗、导航目标或刷新结果。 |
| 浏览主滑动、备用滑动、卡片、图片翻页与返回 | 同一 workflow；手势请求槽、图片 pending 与原列表检查点 | 滑动后验证真实滚动，卡片验证详情；翻页确认图片序号，BACK 单独验证返回和位置后推进。 |
| 私聊列表点击、列表滚动、详情搜索、头像与返回 | PrivateMessagesTaskExecutor、AiReplyObservationRuntime、MomoSocialAdapter；选择键、活动请求、任务租约、详情 visit | 私聊点击前再核对目标；详情搜索后重新观察；头像与资料滑动由 executeIdentityGesture 结算，返回验证独立。 |
| 招呼入口搜索、入口、资料卡和列表滚动 | MomoSocialAdapter、ReceivedGreetingsEntrySearchController、导航与列表控制器；搜索代次、入口请求、卡片提交时间 | 搜索完成读取新视口；卡片与列表滚动各自只结算一次，继续等列表或视口证据。 |
| 招呼头像、原行、详情和交接 | ProfileCapture、MomoSocialAdapter、ReceivedGreetingsTaskFlowController；原行选择对象、请求、来源窗口与原租约 | 原行点击回调只结算当前请求；缺来源继续观察，已确认冲突保持隔离。头像误入资料页沿原 BACK 路径返回，确认原列表后才交接。 |
| 输入、发送、图片与拦截 | MomoDraftTransactionController、AiReplyDraftCoordinator 及媒体/拦截子事务；发送段、stepTicket、命令 permit | 未知发送仍只读核验；手势完成不能生成发送收据或开关 ON 证明。 |
| 实际平台派发 | GestureExecutionCoordinator → AndroidGestureDispatcher 完整重载 | 写入前复核 canDispatch，平台调用边界通知 onPlatformDispatch。队列受理不产生到达证明。 |

本批回归沿用浏览、招呼两条黄金入口以及 MomoIdentityProfileRecoveryTest，私聊沿用原闭环。实际 Android 设备复跑待验。

## 第七阶段 B 批：旧入口与恢复接线（基线 397c747d）

| 编号 | 引用及实际接线 | 处置与验证 |
|---|---|---|
| 7-03 | MomoBrowseAdapterComponents 把 BACK 受理值传给 MomoNavigationController.performBack。全仓 Kotlin、测试、方法引用、资源与反射名称查找仅命中声明和这段构造。 | 退出内部 Boolean 方法与构造注入。实际聊天、资料页、招呼列表和浏览返回仍经 NavigationTransactionPolicy 与各自目的地复核。 |
| 7-10 | AiReplyDraftCoordinator.writeNext、verifySegment、verifyAndFinish 只有组内引用。未发现外部、测试、持久化或反射入口。主链使用 writeMessageSegment → sendMessageSegment。 | 退出孤立的内部发送链与其专用重试常量。主链发送前保存分段证据，未知状态只读核验，沿用 ReplyLedgerPersistenceTest 与两条聊天黄金闭环。 |
| 7-11 | GestureExecutionCoordinator 调用含 commandId、canDispatch、onPlatformDispatch 的重载，AndroidAccessibilityGateway 显式转发至 AndroidGestureDispatcher，在平台调用边界报告。MomoSocialAdapter 覆写带请求有效性判断的异步读取及带回调的 sendDraft，注入 ChatMessageReadCoordinator 和草稿主链。 | 生产无简化重载回落。保留现有接口兼容默认值；未来新增实现仍应核查完整重载。 |
| 7-05、7-13 | AppCompositionRoot 建立单一进程恢复 manager，AI 与浏览均显式注入；UiWriteAuthorization 接收 currentWriteRoute 和恢复状态。私聊、招呼检查点各有任务身份与调度记录；浏览独立验证 primary 和 ACCOUNT_BROWSE_CHECKPOINT。 | 保留分通道检查点与无 manager 的隔离 fixture。现有架构退化检查覆盖根注入丢失与未绑定事件绕过 manager；PageRecoveryHandoffTest 与三条黄金闭环覆盖恢复、交接和返回。 |
| 7-12 | 招呼列表 settle/incomplete 的旧 Handler 回调原来仅复核导航阶段，相同阶段可经任务交接重新进入。 | 替换为服务 PageObservationCoordinator.scheduleReadOnlyObservation。保留一个本地待决请求、原延时和只读树检查；迟到回调同时验证请求、运行代次和原租约。新增同名招呼任务换租约、已取消回调到达、重复回调与正常续接的生产组件回归。 |
| 7-06 | recycle 属于各节点资源所有者；两类 checkpoint clear 各管自己的存储；两处 SHA-256 分属主 APK 与插件；两个 checkpoint reset 归属不同任务；NodeDumpFormatter 的 bool/int 为类型输出；intersect 属于独立几何模块。 | 前五组保留；intersect 留作纯函数候选。showNodeMoreMenu 在生产仅命中私有声明，架构测试仍引用该声明；留作独立 UI 候选。 |

设备上的窗口、输入与交接结果须独立复核。CI 结果以本批提交对应的实际运行记录为准。

## 第七阶段 C 批：审计证据覆盖与治理台账收口（2026-12-02，PP）

- 仓库 `ttiaogou/FRDM`，授权分支 PP；reviewedHead `c8adccede769e60194b3a94ac8858d60409d23f7`，reviewedTree `f076ee952dfff9dea9733c1627e064c698d14325`（707 个 tracked blob；434 个生产 Kotlin 文件；完整 tree 未截断）。A 批 `397c747d2c23220d83d3ad8ea8fc42a311bd7737` / [CI #1399](https://github.com/ttiaogou/FRDM/actions/runs/47028929759) success；B 批 `c8adccede769e60194b3a94ac8858d60409d23f7` / [CI #1401](https://github.com/ttiaogou/FRDM/actions/runs/47030437942) success。A/B 合计 2 个提交、14 个修改路径、无新增或删除文件。B 的内部 Boolean BACK、孤立草稿链退出和招呼观察租约接线见上节；自动化通过不替代 D 批最终引用复查或真机验收。
- #1401 架构 173 tests OK、ARCHITECTURE CHECK PASSED；业务/动作组、Freedom APK、OCR APK、verified APK 发布成功；CodeQL 按现有 PP push 条件 skipped（不是 PASS）。实际 [Gradle XML artifact](https://github.com/ttiaogou/FRDM/actions/runs/47030437942/artifacts/15683777396) SHA-256 `31f30ae895c61fe42310461600cf1362c49a5b67766871c15dc19d5e615901c6` 已校验：13 suite、76 tests、0 failure/error/skip（其中 OCR 插件单独 6 项；业务验证器现有扫描范围 12 suite、70 项）。三条黄金主入口各执行 1 次；平台输入为夹具，不是真机操作。
- C1 / 7-07：G01A 当前 11 处缺失候选（职责表 10、历史检查点 1）；历史路径均在固定 commit `5454508c90b1f979e42287edfafca2d1ffcdf43b` 完整 tree 中存在。只更新失效职责关联及历史链接，不改原验收事实或历史测试内容。职责表现行证据链接核对到实际源码与 XML；已批准能力编号和三条主入口不改。现有 `business_capability_evidence.json` 增补已实际执行的独立组件支撑套件：ownership→PageRecoveryHandoffTest、ocr→OcrProtectionTest、media→MomoPrivateFollowUpRecoveryTest、recovery→PageRecoveryHandoffTest/MomoPrivateFollowUpRecoveryTest、storage→ReplyLedgerPersistenceTest、diagnostics→RunDiagnosticsStabilityTest/OcrProtectionTest。原 13 组、原 trace_suites 和 accepted_cases 保留；不把组件测试冒充新的设备验收。验证器/CI 触发策略不改。新映射要求对应 suite 有真实通过报告且不得有跳过；当前 baseline 的实际报告包含全部套件，C 新提交仍待 CI。
- 当前支撑证据（#1401）：MomoIdentityProfileRecoveryTest 16/16（bothProductionProfileCaptureLanesShareScrollSettlementAndRejectStaleCallbacks、dispatchAndClickSourceFactsDoNotInventSuccessOrFailure、delayedGreetingSnapshotBelongsToOriginalRunAndLease）；MomoPrivateFollowUpRecoveryTest 4/4（checkpointFailureAndTimeoutRetainChildAndRetryOnlyAfterSourceProof、ambiguousSendDoesNotReopenAlbumEvenAfterTimeout、provenUnsubmittedSendReturnsToVerifiedSelectionInsteadOfWaitingForAnImpossibleReceipt、selectionRecoveryRequiresPositiveZeroAndInterceptionKeepsVerifiedOn）；PageRecoveryHandoffTest 7/7（lateNoticeCannotUseAReplacedLeaseEvenWhenTaskAndGenerationAreUnchanged、heldPageObservationRequestIsReadOnlyAndScopedToCurrentTask）；ReplyLedgerPersistenceTest 7/7（migratesBothLegacyLedgersAndPreservesEverySendField、newWritesAndTransitionsRemainEncryptedAndDurable、failedEncryptionAndAtomicPublishDoNotDestroyExistingData）；RunDiagnosticsStabilityTest 11/11（sameWindowIncidentsCannotStealEachOthersTreeOrScreenshot、ocrNodeEvidenceRequiresOriginalRunGenerationAndSeparatesSourceFromLiveExport、pendingScreenshotDoesNotBlockFurtherIncidentWritesAndCannotRewriteSeal）；OcrProtectionTest 16/16（globalExportIncludesStandaloneLogsWithoutRequiringARunAndOmitsAbsentLogs、standaloneDiagnosticDrainPreservesNativeStageAndTerminalFrame）；手势策略三套共 6/6；OCR 插件 OcrRecoveryProtectionTest 6/6。
- C3 / 7-14：R09B inventory 434 文件、4063 simple_functions、98 interface_types、1 单引用私有候选、6 相同方法体组。advisory 不证明语义重复或动态不可达；原安全、架构、回归与发布门禁维持。历史设备行为仍是契约；11 处链接修订不等于逐断言替代证明。OWN-21 的实际联系人账本存储失败边界、OWN-22 图片池资源导入/发布/移除、OWN-23 平台节点完整寿命/兼容端口、OWN-31 配置 UI/原完整组合导出（双样本、未封存、旧关联与未关联历史、清理保护）、实际完整拦截控制链及设备行为均保留 VERIFY_PENDING/NOT_RUN；现行测试只证明列出的边界，不关闭 GOV-001、BGP-AUD-001、R09G-G06/G09。未对其执行新的生产改动或测试删除；缺少等效保护证据交 D/独立授权核查。5F/5G/5H 仍延期专项。
- C2 / 7-08：工程源码归档 [#266](https://github.com/ttiaogou/FRDM/actions/runs/47030437878)，[artifact](https://github.com/ttiaogou/FRDM/actions/runs/47030437878/artifacts/15681969249) SHA-256 `979470c8392f5f01389bfb33887cf529a0abc6de66aa885d8148db01a5cbb3a8` 已核验；四 TXT 的 commit header 一致，111/65/42/22 共 240 个源码段 SHA-256 均正确且文件名唯一。依据现行 workflow 分类与完整 tree 交叉核对，434-240=194 个生产 Kotlin 未纳入（覆盖 55.3%）。现有导出不保留原路径，不是全仓源码。依 C 批任务书的独立 workflow 授权边界，本批不改 `.github/workflows/export-pp-source-txt.yml`；下列补取清单固定为 B 基线，工程导出覆盖缺口仍 OPEN，若另获授权才改为互斥穷尽分类及 manifest。Manifest、AIDL、构建/CI 配置、资源另依完整 tree 按需审计，不将 434 Kotlin 的覆盖定义冒充所有 tracked 文件。运行日志唯一用户导出不变。
- C4：本次仅更新现有治理文档、原设备契约的历史映射说明及已有能力证据 JSON，不改生产、测试实现、原断言、配置、运行日志或 CI workflow；无新增/删除文件。记录的是已验证 B 基线和候选 C 差异；C 提交 CI 以实际结果为准，D 批最终全仓复查与真机独立验收尚未完成。

### C2 固定 SHA 工程源码补取清单（194 项）

每行是当前 Git blob SHA 与相对于仓库根目录的原始路径。通过 GitHub 授权接口按固定 reviewedHead 读取并核对 blob；这是本次审计的补取索引，不是新的运行时导出或新的规则，也不声明已执行逐行语义核验。未来 HEAD 变化时应重新生成差集。

```text
7db3e331e630cdb5808728c41f972a39bddc0c5a  app/src/main/java/com/freedom/accessibility/gesture/GestureCalibrationController.kt
6efd132c1cd74f6da19da2c49b25b3685b2eb9e1  app/src/main/java/com/freedom/accessibility/gesture/GestureCalibrationHost.kt
2464e472d89a0473ef971fedbf8358c131ff310b  app/src/main/java/com/freedom/adapters/accessibility/android/AccountBrowseGesturePortAdapter.kt
613b7ccdaa34d084a7bea09e558f29f31a6edaec  app/src/main/java/com/freedom/adapters/accessibility/android/AccountBrowseNavigationExecutor.kt
59e7cb48b300fdd4f7256a78a4e37e811782b6f8  app/src/main/java/com/freedom/adapters/accessibility/android/AccountBrowsePopupExecutor.kt
2ae8b8633539b060ff62524ff2f7c94defee7603  app/src/main/java/com/freedom/adapters/accessibility/android/AccountBrowseScrollExecutor.kt
4f554b193371269082187a5fc2bf7744c86effeb  app/src/main/java/com/freedom/adapters/ai/AiHttpTransportSupport.kt
8af8c4772b2415924e64d63cdd47a5e37bb5dea8  app/src/main/java/com/freedom/adapters/ai/DeepSeekAiModelTransport.kt
70e73359219880554132f75f193749ac9d81288b  app/src/main/java/com/freedom/adapters/ai/OpenAiCompatibleAiModelTransport.kt
a3bff1917154989972fc159fd5b63a94545a4a18  app/src/main/java/com/freedom/adapters/android/AndroidAppLabelResolver.kt
6ac976566d337e328c13c1e46a43d14cbcec76f6  app/src/main/java/com/freedom/adapters/android/gestures/AndroidGestureCalibrationHost.kt
5c1c3c1a5a964ac47ac84db0867a5955072c5a0a  app/src/main/java/com/freedom/adapters/android/gestures/AndroidGestureCalibrationPresentationAdapter.kt
2a7369896c6ae6d1eabc1d275c36c90edf9199c8  app/src/main/java/com/freedom/adapters/android/gestures/GestureTuning.kt
6497f3253c1aa7a289c8645d8c863d76ec28b77b  app/src/main/java/com/freedom/adapters/android/gestures/MomoGesturePolicySettingsProvider.kt
b51aff6f0811536b34ca50525cb07aa34ea4980d  app/src/main/java/com/freedom/adapters/social/momo/AccountBrowseAndroidModels.kt
608de5bd4f7b8219bbced92096446f8e7a8eb0a9  app/src/main/java/com/freedom/adapters/social/momo/MomoAlbumGesturePermit.kt
c947c3e0c87e32f8fedf5b76b746791ded1e6785  app/src/main/java/com/freedom/adapters/social/momo/MomoAlternativeFingerprintPolicy.kt
4895a4b7a2704cd5dc719b0a7ed46b2d25defa13  app/src/main/java/com/freedom/adapters/social/momo/MomoAppDescriptor.kt
45b5272e75cb4fe7063e4b4e7bbdecb231a0858a  app/src/main/java/com/freedom/adapters/social/momo/MomoAvatarClickTransactionState.kt
38213acdb5353e60329e4c02d62ca500edc959bf  app/src/main/java/com/freedom/adapters/social/momo/MomoChatListSessionExtractor.kt
d680b3b6d3cd3f4e90cc76336ab35fef2e7d8b6b  app/src/main/java/com/freedom/adapters/social/momo/MomoChatListSessionPolicy.kt
c66778aec008f16a078d7dcaacd2f75b0c216f48  app/src/main/java/com/freedom/adapters/social/momo/MomoChatMessageDirectionPolicy.kt
830a1a38d32b76c75d07977890501c8bed662eb2  app/src/main/java/com/freedom/adapters/social/momo/MomoChatPageModels.kt
eebc458000b99ec5e467df31da4c7ea3f10b3ad5  app/src/main/java/com/freedom/adapters/social/momo/MomoChatRowCandidatePolicy.kt
2261d8c4b9ab63a4904169c31560b2b001e39297  app/src/main/java/com/freedom/adapters/social/momo/MomoChatTextContainerPolicy.kt
157669228410b8cc13d1bb167d3e20114c610658  app/src/main/java/com/freedom/adapters/social/momo/MomoChatUiTextFilter.kt
43a0ec1c3447c4d29cdb2a716b70c7eb236b7026  app/src/main/java/com/freedom/adapters/social/momo/MomoDraftInputController.kt
5c49f1cea40303952b9fa4d35358dff6d6938165  app/src/main/java/com/freedom/adapters/social/momo/MomoDraftTransactionController.kt
b460ca9bcdf793a9f261cf25493b36b16e8f0010  app/src/main/java/com/freedom/adapters/social/momo/MomoDynamicCardSelector.kt
1bf7f3846eccd32f0c689e2ef044ed03ae2ed5bb  app/src/main/java/com/freedom/adapters/social/momo/MomoDynamicDetailFingerprintPolicy.kt
1e81684859164a92d6de98a55dc560dd4f190576  app/src/main/java/com/freedom/adapters/social/momo/MomoFeedGestureController.kt
1cb75c2b95b260d2a12274d9d0a555dc03851d02  app/src/main/java/com/freedom/adapters/social/momo/MomoIdentityVerificationResult.kt
fcd3241e3120968db29061d3b195e84021aa0bc0  app/src/main/java/com/freedom/adapters/social/momo/MomoImageEntryPolicy.kt
371732c70674705290a80e4065adb65f47b187c5  app/src/main/java/com/freedom/adapters/social/momo/MomoImageSendTransactionController.kt
5ff5a8e2e2dc52f9ed2d0572e6a9b01fdda152d4  app/src/main/java/com/freedom/adapters/social/momo/MomoInterceptionTransactionController.kt
5fdacef82d4831da9a2a11833b0bd24e54f36129  app/src/main/java/com/freedom/adapters/social/momo/MomoMessageTabAnchorResolver.kt
5b8876812b6ddabfad826f30cb0e614409d61230  app/src/main/java/com/freedom/adapters/social/momo/MomoNavigationController.kt
df39945103fb16e193cefcdac85a5bf84162b382  app/src/main/java/com/freedom/adapters/social/momo/MomoNodeReadFallbacks.kt
d4d19a43298c69de3edfc610b0c9a536c1b080fb  app/src/main/java/com/freedom/adapters/social/momo/MomoPageIdentityMemory.kt
0e39f64739084707bf56dc68da4ca5e4d240ab5c  app/src/main/java/com/freedom/adapters/social/momo/MomoPopupCandidatePolicy.kt
fc6cb97492673d604c667782805b22372689bf5e  app/src/main/java/com/freedom/adapters/social/momo/MomoPopupScanDepthPolicy.kt
b38815ffb4e76a73cc5afb39a9eacf0a062b939d  app/src/main/java/com/freedom/adapters/social/momo/MomoPrivateFollowUpController.kt
239198300ed50d3bbe24aa1f5ff2dbe098fdecae  app/src/main/java/com/freedom/adapters/social/momo/MomoReceivedGreetingsEntryPositionMemory.kt
d41d70af4fd507dec8f82e4404699c5c10c9467f  app/src/main/java/com/freedom/adapters/social/momo/MomoReceivedGreetingsEntrySearchController.kt
946467e8eec070ac6cc226e845f1ff3b1a88f1e7  app/src/main/java/com/freedom/adapters/social/momo/MomoReceivedGreetingsEntryTapPolicy.kt
530256f13b8f444928a49d997cf3e80a959016b8  app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiActiveCardResolver.kt
662b4d61b70fcbceeb57ac247161826afe0a8d52  app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiAutonomousBrowseController.kt
2571b4c6719caab7fa956a8a32fcd3614cab0b1b  app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiAvatarTargetPolicy.kt
428eca8f5fa6c1b849858f3dd67d0a51a2184140  app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiCardListTapPolicy.kt
4f9094a13631680ac5a37c631c0d28e1b37486af  app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiIdentityFingerprintPolicy.kt
c4b221e433c7650239206eb7e0235966d0291952  app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiListReturnConfirmationPolicy.kt
2bb16e669010c5fc4d11061f484b09179a7f07cd  app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiNavigationFlowController.kt
e57c3ea4faee6ccd08429855a87f55790b28c146  app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiNicknameClickHitPolicy.kt
0bdcaac1d7520f7e08afc213b138e2fe05d21ae6  app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiPlatformIdentityParser.kt
cae7e92c8ecc5a2ca0a065e3adbcc423859581db  app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiProfile.kt
fdd7f61ff1109a9eabd9bd94b59fa08995894657  app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiProfileScrollPolicy.kt
4743a8859c615cdabfc783f751bf3159cb38e067  app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiRowClickHitPolicy.kt
c050ebb558a022d99d1a7f9e922e20e4da58aa2f  app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiRunGenerationGuard.kt
946ffe3e5afd1e72675f7fbb48aad55c98b3f071  app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiTraversalCheckpointStore.kt
68fefa1c46b1ae2d67f63501f7285673a29ce990  app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiTraversalState.kt
3e0a9a3d4d144c5ad916f7f417bc0fb5ec156d8c  app/src/main/java/com/freedom/adapters/social/momo/MomoSendControlEligibility.kt
c36fe4bde5c61f3eb4bc7c4d4afb45540dfd1848  app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt
a8219bdbcdf2ac78fd40ecac8e0c3a574d155ec5  app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapterComponents.kt
b812edf273cf0c45af16e80ae1a3e41bdb8085e8  app/src/main/java/com/freedom/adapters/social/momo/MomoWindowPageFingerprint.kt
60ecc9f35866340a357ee2bbe1cf22d0e4650950  app/src/main/java/com/freedom/app/AppCompositionRoot.kt
9a42f2f9634210353bcd2504c93ff75e785f330c  app/src/main/java/com/freedom/application/ports/AiModelCloudConsentSettings.kt
aa70a138126b2dd0f2de521feb709021eb7d618e  app/src/main/java/com/freedom/application/ports/AppLabelResolver.kt
16ca435bad96fe59a0bebb08e9b02396e7f8b83d  app/src/main/java/com/freedom/application/ports/GestureCalibrationPresentationPort.kt
6ccb54636ca6d055ee130365ee48d1976f628538  app/src/main/java/com/freedom/application/ports/GestureSettingsRepository.kt
b3d1767983be971bedc70250f56aa8b35e074cce  app/src/main/java/com/freedom/application/ports/ImagePoolResourcePort.kt
463c50a89feced5717bb880d2f262c7d267e97a7  app/src/main/java/com/freedom/application/ports/TaskLaunchParametersRepository.kt
e1cdfc78732cd5ac4ccb4eec57207a0b54c208d9  app/src/main/java/com/freedom/application/TaskLaunchParameters.kt
91857ea9a292a3ad35e027f521e0485997fbb4f0  app/src/main/java/com/freedom/data/AccountBrowseCheckpointDataStore.kt
63c933319dbc48fd903093f60adb2bab1d1b03ed  app/src/main/java/com/freedom/data/ai/AiReplyPersonalizationStore.kt
a8755a7098ed50fe6b4b63d45b257000916712fe  app/src/main/java/com/freedom/data/ai/EncryptedAiModelConfigurationRepository.kt
29da586a6723ef2ca1d515abcdef8a112415d351  app/src/main/java/com/freedom/data/ContactMessageLedgerDataStore.kt
f68af490e9b6b39743ba6c79b255dafd07259a34  app/src/main/java/com/freedom/data/database/AndroidKeystoreConversationStoreCipher.kt
f2618d06d816034d0e10d4ddc47a72a2d606144a  app/src/main/java/com/freedom/data/database/LocalConversationRepository.kt
80946108b50c240d6e3a29346125c87b7b3b57a6  app/src/main/java/com/freedom/data/database/LocalReplySegmentTaskRepository.kt
791da89ad43e35cf8b0bb4e4cec8551a0d1ea044  app/src/main/java/com/freedom/data/database/LocalReplyTaskRepository.kt
20499e63d963c82df780539a4e8987cd323e9ec3  app/src/main/java/com/freedom/data/ImagePoolMediaStore.kt
a8efab7b9b685547c36fe9543a50a658f4eb81f6  app/src/main/java/com/freedom/data/PrivateMessagesTraversalCheckpointDataStore.kt
f54a6671dcb240c9379ed43ceac8840301b1a55d  app/src/main/java/com/freedom/data/RunEventRollingStore.kt
05b5d2de4d01d66cca58688eb8d1e2377139a70d  app/src/main/java/com/freedom/data/RunModePreferences.kt
a49b15470d29582e4aa7abfc0e98b8e1effa98e7  app/src/main/java/com/freedom/data/SharedPreferencesAiModelCloudConsent.kt
c957b087cdbd953b50f565b8e1a86a79ccbedf1c  app/src/main/java/com/freedom/data/SharedPreferencesGestureSettingsRepository.kt
47f8b2ddc868199c26e82c7698474bc941d8ed11  app/src/main/java/com/freedom/data/social/momo/MomoSayHiTraversalCheckpointDataStore.kt
3d19c73d564da97591f161e99406fdadf5d29ce3  app/src/main/java/com/freedom/data/social/momo/ReceivedGreetingsSendReturnDataStore.kt
6394df949793585cf638077838651c4ffde2aa05  app/src/main/java/com/freedom/data/TaskLaunchParametersStore.kt
0cafcf9980b7d16398ccbb439b9f0f42dd2ababf  app/src/main/java/com/freedom/MainActivity.kt
e7455b15d6b449baf2f30126c92777231ae340a6  app/src/main/java/com/freedom/ui/calibration/GestureCalibrationUiController.kt
c344c1cbd829b5cc9e7f52a7d431eec1dba254cd  app/src/main/java/com/freedom/ui/config/AiModelConfigurationScreen.kt
fd98273cab4808aa616d7bb8c2640034dd576d97  app/src/main/java/com/freedom/ui/config/ConfigPanel.kt
c1b611d60f0384c44ca38691fbead5699f5abc35  app/src/main/java/com/freedom/ui/config/ConfigurationHome.kt
6834b537c96366a4f3324c030748d71199b64ff0  app/src/main/java/com/freedom/ui/config/PersonalizationScreen.kt
1d0267fa657791b560fc1ecdb8632c003ba65036  app/src/main/java/com/freedom/ui/config/TargetAppEditor.kt
d075657f38c77163ab579f091e3746bad8eb520b  app/src/main/java/com/freedom/ui/theme/FreedomUi.kt
440861bfdb904933971306a053087f7fda9b4983  business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseInteractionEventClassifier.kt
4f67c1281bf0603bf3468caf7a23816d65979381  business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseInteractionPolicy.kt
f97aa233c5ea257bf4c91836d529be5c54a02bbd  business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseModels.kt
9710bdfde43a0269aadd309013577e89c7a6f1b6  business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseScheduler.kt
03dab0b716daf5ea85fa064026a8ef348a3ee70d  business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseSessionState.kt
6398f1e1e35c435ce11002961261218a7a36c249  business/src/main/kotlin/com/freedom/features/accountbrowse/DetailDwellScrollPolicy.kt
0f965a6cd6d6e030504e070fed6900e67b61107c  business/src/main/kotlin/com/freedom/features/accountbrowse/DynamicTabStartupScrollPolicy.kt
e9159842496a7c387fc0544136c8e4c47daeb321  business/src/main/kotlin/com/freedom/features/accountbrowse/FeedPositionMatcher.kt
d4fc526beb7143f4578b7cedd5057da45556b1f6  business/src/main/kotlin/com/freedom/features/accountbrowse/FeedRefreshVerificationPolicy.kt
1b763f9ed76b6517e3fefe4d931f22bd653db058  business/src/main/kotlin/com/freedom/features/accountbrowse/FeedReturnStability.kt
1e5595b60d497acc75e1a2d5ce13a6da89dd8c5c  business/src/main/kotlin/com/freedom/features/accountbrowse/FeedReturnVerificationPolicy.kt
c05ed245d756d4a860e12c453c91c5a7069a8f2b  business/src/main/kotlin/com/freedom/features/accountbrowse/ImageBrowsePlanningPolicy.kt
0430080f5d540828291d72e6db7120f3c997fe54  business/src/main/kotlin/com/freedom/features/accountbrowse/ImagePagingProgress.kt
4c1dea548f40224cb595b0c736d7ca71028d6466  business/src/main/kotlin/com/freedom/features/accountbrowse/ports/AccountBrowseCheckpoint.kt
6f471e32d41323b3aae5b8158a67c4cd3a1aa7bb  business/src/main/kotlin/com/freedom/features/accountbrowse/ports/AccountBrowseGesturePort.kt
25b4a75ce5095f00b4d3446b0a8e94dfb6cfacd1  business/src/main/kotlin/com/freedom/features/accountbrowse/ports/ImageIndexReadResult.kt
e721bb27cc4083863ba072153dd130ff2a6aff5d  business/src/main/kotlin/com/freedom/features/accountbrowse/ports/SocialBrowsePort.kt
53cbccb8f3643ab1fe28b4e6f26319bd34431dd4  business/src/main/kotlin/com/freedom/features/aireply/ai/AiDecisionGateway.kt
0aea35ca03b6a3f197d639f2ac71077a91897c83  business/src/main/kotlin/com/freedom/features/aireply/ai/AiModelConfiguration.kt
8014a81dcd56b50a488169351f1c3c57531a870b  business/src/main/kotlin/com/freedom/features/aireply/ai/AiModelPrivacy.kt
57eaa4d59b0a1196cd56b920aa18c5a9c11d1e1b  business/src/main/kotlin/com/freedom/features/aireply/ai/AiModelProvider.kt
b7c24de27f7c0a5510d98260d391ef326a4157cc  business/src/main/kotlin/com/freedom/features/aireply/ai/AiReplyDecisionEngine.kt
24481d057024d1411e5598be7c4c90f904e776f5  business/src/main/kotlin/com/freedom/features/aireply/ai/AiReplyDecisionJsonParser.kt
4b5c6fe706e23209ca5258be4b39307e8f290c25  business/src/main/kotlin/com/freedom/features/aireply/ai/AiReplyPersonalization.kt
f47446bea85e655691bc17d4228aadc6bab3dcf1  business/src/main/kotlin/com/freedom/features/aireply/ai/AiSafeConversationText.kt
bc1d72b7f0a1f00aca902373179a54ab035a5c89  business/src/main/kotlin/com/freedom/features/aireply/ai/ConversationContextManager.kt
eee83c8ba9c23986dbb74749d68cd32329e79dbe  business/src/main/kotlin/com/freedom/features/aireply/ai/DraftHistoryMerger.kt
a70177c3bc0654fc75bf225d8c28c5b11c4a4450  business/src/main/kotlin/com/freedom/features/aireply/ai/DraftSegments.kt
67c3d1b8d22882193545f10c8fa6b59845e54b02  business/src/main/kotlin/com/freedom/features/aireply/ai/EngineBackedAiDecisionGateway.kt
e3335ed3a56faf4a1107dd50a66e5d23ae6c00df  business/src/main/kotlin/com/freedom/features/aireply/ai/ReplyMessageSegments.kt
54601e6c6aee78b15c196ad335248d8e3401979e  business/src/main/kotlin/com/freedom/features/aireply/ai/ReplySegmentTask.kt
80273f9cc435784d53d5072bc204619c0d76d049  business/src/main/kotlin/com/freedom/features/aireply/ai/ReplyTaskRepository.kt
5fb688bde2b959698ecf4a0d9eb02be09473fe3c  business/src/main/kotlin/com/freedom/features/aireply/ai/VisibleDraftContext.kt
b0c48012c0d3020b1fac02931e6f0757a84cb6ca  business/src/main/kotlin/com/freedom/features/aireply/AiReplyTaskOwnership.kt
430362a567faf16a43722dca2fd467060dcf6d82  business/src/main/kotlin/com/freedom/features/aireply/application/message/ChatMessageParser.kt
68b95c9e13707cddce7ea0f636c9e4db88290409  business/src/main/kotlin/com/freedom/features/aireply/CheckpointVerificationWiring.kt
8c6fe8425be052d39c714bd9a9e873931f38d0c8  business/src/main/kotlin/com/freedom/features/aireply/domain/contact/ContactMessageLedgerRepository.kt
00ac4f03c230f8bd9a30a4bd1b5f6e8594d05df3  business/src/main/kotlin/com/freedom/features/aireply/domain/contact/TemporaryContactMessageLedger.kt
fb0f8d7449f6e102c5d9ddc48b1d4a0d5f99a456  business/src/main/kotlin/com/freedom/features/aireply/MessageListCheckpointVerification.kt
e950605d18135082dcc9608540e3da9accc27d61  business/src/main/kotlin/com/freedom/features/aireply/MomoInboxPageRecognizer.kt
e59b8e20cacc9e47ed603cf3cb589e66ecf6bdd2  business/src/main/kotlin/com/freedom/features/aireply/MomoReceivedGreetingsPageRecognizer.kt
f374873984e5f28f93e496d331aaf5944e22559a  business/src/main/kotlin/com/freedom/features/aireply/policy/AiReplyPolicyRegistry.kt
40eafe2b8de5b4490e08a0b9acac42ce296fbf50  business/src/main/kotlin/com/freedom/features/aireply/policy/AiReplyTaskPolicyDefaults.kt
d7c71e8846e7a9600f1ff0d822e91eba4db62767  business/src/main/kotlin/com/freedom/features/aireply/policy/ConversationFilterPolicy.kt
17bce36ed02bf31b84dd22bffe4925f0d1361a82  business/src/main/kotlin/com/freedom/features/aireply/policy/PolicyRegistry.kt
edec90ba4670cc4ae9d6b8d80a0619f5902d2041  business/src/main/kotlin/com/freedom/features/aireply/policy/PrivateMessagesPolicy.kt
3832d82055ed3ca88d23afebc4d91aaef38b56da  business/src/main/kotlin/com/freedom/features/aireply/policy/ReceivedGreetingsPolicy.kt
38a6b5c265984f510d87bb75a0fffe378a6f75c9  business/src/main/kotlin/com/freedom/features/aireply/policy/TaskPolicy.kt
86307fc20f6523d8797577e30720eb1b584ea6e9  business/src/main/kotlin/com/freedom/features/aireply/ports/ChatDraftInputPort.kt
fe80d9e3ac1a73522735e3ff036772d6a79a5f6f  business/src/main/kotlin/com/freedom/features/aireply/ports/ChatMessagePort.kt
44b46982e47f0c9fb4773ff218fcc65b7cdf5eb3  business/src/main/kotlin/com/freedom/features/aireply/ports/ChatPagePort.kt
bd4a945fd3c7835704e7731f7f1c862f18ff4b7f  business/src/main/kotlin/com/freedom/features/aireply/ports/ChatSessionManagementPolicy.kt
9fcc3aa15bf671f73301b8aa5cccf9a40d3bef2b  business/src/main/kotlin/com/freedom/features/aireply/ports/ChatSessionManagementPort.kt
c6653d897158fe6191aec37bffe250e2e730716c  business/src/main/kotlin/com/freedom/features/aireply/ports/MomoSayHiTraversalCheckpointRepository.kt
54644c8ae2066ff0e0918916d52f72223ea4d992  business/src/main/kotlin/com/freedom/features/aireply/ports/PrivateChatFollowUpPort.kt
189e7ff7c7997fba0d36777534aa50f4a69e1e90  business/src/main/kotlin/com/freedom/features/aireply/ports/PrivateMessagesTraversalCheckpointRepository.kt
86c43de8c9dde406aa65ee93f9352dd852d92221  business/src/main/kotlin/com/freedom/features/aireply/ports/ReceivedGreetingsSendReturnJournal.kt
f5795ece6266638e803e339928fb8a13599ed889  business/src/main/kotlin/com/freedom/features/aireply/PrivateDetailMessageSearchPolicy.kt
df242c8133111979df32315f550068383d5a9538  business/src/main/kotlin/com/freedom/features/aireply/PrivateMessagesTaskController.kt
f5caf89f4052c3d35c5f4e8ac08527c5bb7aabb2  business/src/main/kotlin/com/freedom/features/aireply/PrivateMessagesTaskExecutor.kt
a28a33cd55188a5bcd9eec719ca173c5ce57d9d2  business/src/main/kotlin/com/freedom/features/aireply/PrivateMessagesTraversalTaskExecutor.kt
e313a29018b7a10d25b21e78fb196c24a538fe19  business/src/main/kotlin/com/freedom/features/aireply/ReceivedGreetingsCheckpointVerification.kt
1be48a0e165b443db5ad70bd333043f6e35c8e1e  business/src/main/kotlin/com/freedom/features/aireply/ReceivedGreetingsPageArrivalWatcher.kt
23975608390623262815fe280a33f878945c1a21  business/src/main/kotlin/com/freedom/features/aireply/ReceivedGreetingsTaskController.kt
e0d69de1cc526b07714ecb0e6bd8b5650f89a761  business/src/main/kotlin/com/freedom/features/aireply/ReceivedGreetingsTaskExecutor.kt
3fa119f83a6222edd6c96cb537e25247c479af2c  business/src/main/kotlin/com/freedom/features/aireply/ReceivedGreetingsTaskFlowController.kt
f0609031962c7c8639ef013c81987d86656d8d94  business/src/main/kotlin/com/freedom/features/conversation/domain/contact/ContactHistoryResolver.kt
2c48d95e4654dfcb949c1e18e47a551970c36650  business/src/main/kotlin/com/freedom/features/conversation/domain/contact/ContactIdentity.kt
7bc64ad3952220596bb27fe3a7a4e3d58baf1060  business/src/main/kotlin/com/freedom/features/conversation/domain/contact/ContactIdentityManager.kt
4e08b57c811186e3e8efc108c7322c4cedf521ae  business/src/main/kotlin/com/freedom/features/conversation/ports/ConversationRepository.kt
7666459c17a4bd72665989c46a17791b6f30fe51  business/src/main/kotlin/com/freedom/features/gesture/GestureChoreographyRunner.kt
c78229ae09128ff98249658af72ef44d9d82879c  core/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureCoordinateRegion.kt
d906eb5c635823b0526f2b114e8ced214480dac2  core/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureDynamicsContracts.kt
a4a4d6c0cdef3056bfdb5092813bd8a905259bf7  core/src/main/kotlin/com/freedom/core/accessibility/gesture/GesturePolicyPort.kt
3b5dcd043216e3ab09bba86178239558beeb662d  core/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureTimeDistributionPolicy.kt
3da1e93cef79a7298cb9528d4fabcea44fa6ef5a  core/src/main/kotlin/com/freedom/core/accessibility/overlay/FloatingButtonPlacement.kt
406d93c78fcbd6f79cb98a23e26df29cb6858c22  core/src/main/kotlin/com/freedom/core/accessibility/overlay/FloatingButtonPosition.kt
1f56b0908852c4203b8c75ada13086c994f4ced7  core/src/main/kotlin/com/freedom/core/accessibility/overlay/NodeBoundsHighlightPlan.kt
8cbd0d711ebe51f9c29a2181722333f50b665835  core/src/main/kotlin/com/freedom/core/accessibility/overlay/NodeBoundsHitTester.kt
5dc975ea5960abe7b4bce5ce2d736cffc3132b2b  core/src/main/kotlin/com/freedom/core/accessibility/overlay/OverlayPort.kt
c2f9023f9c8cc9a4085f21037438feeece3eeab8  core/src/main/kotlin/com/freedom/core/accessibility/overlay/RadialMenuGeometry.kt
96b076ba73a19b70e07b2330d5532a2551ea6c21  gesture/gesture-android/src/main/kotlin/com/freedom/adapters/accessibility/android/AndroidGestureDispatcher.kt
6e9f71c410c8b6591cf150c2d73f352ad0cff0dd  gesture/gesture-android/src/main/kotlin/com/freedom/adapters/accessibility/android/AndroidGesturePathFactory.kt
0b97639806e1d5927e142a78329e0bb972166afb  gesture/gesture-android/src/main/kotlin/com/freedom/adapters/accessibility/android/AndroidGestureVisualizer.kt
68622a872be2515fac4fc87d81d1d3a31ea24d6d  gesture/gesture-android/src/main/kotlin/com/freedom/adapters/accessibility/android/GestureTrailOverlay.kt
56679828deb3a71c06d03dffc1a489e4b372ae07  gesture/gesture-api/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureIntent.kt
071af62b11b3667e0cdaad896e8dd7184776a03b  gesture/gesture-api/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureTypes.kt
cb7b809b68fc27676ab606f8c034a333f816e4f7  gesture/gesture-api/src/main/kotlin/com/freedom/gesture/api/GestureApi.kt
cecd55bd1faf08cd6853178ba6b9ea1a722d3f95  gesture/gesture-core/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureDynamicsPolicy.kt
87b6a804b7a9406d2417d59e6738543b8df20a39  gesture/gesture-core/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureGeometryPolicy.kt
dc85bd3f305e0994255c82ed052bd3ef2060e129  gesture/gesture-core/src/main/kotlin/com/freedom/core/accessibility/gesture/HorizontalSwipeConfig.kt
514747f5be49abe44ed38fc8e7c9aa01a64e46a1  gesture/gesture-core/src/main/kotlin/com/freedom/core/accessibility/gesture/HorizontalSwipePolicy.kt
ba4ef6a5d5706abecf4a632a0f6c0c6aaad7eef6  gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/GestureCommandCompiler.kt
ddb4c0c5cca20c1dd7c1eb484ffd4dcaa20902cd  gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/GesturePolicyManager.kt
fdd9cfae14fcfc67b88d12918ee94291e3653a92  gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/GesturePolicyValidator.kt
5c08bdfa24c8ca640550e1983b3df6871298618e  gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/GestureValidationTypes.kt
9024d04a3c71305c12cd5417b5d098db8aad2d70  gesture/gesture-runtime/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureCommand.kt
```

## 第七阶段 D 批：最终调用链复查与已证实历史回归缺口恢复（PP，2026-12-02）

- 本批 reviewedHead `a07197aed9f9c3942393536f4608c93b90dd63fa`，reviewedTree `1d10f9a863a8cff2f561e60f917406cd0d221716`；完整 Git tree 707 tracked blob、434 production Kotlin、14 Kotlin 测试文件（含辅助文件）、55 Python 架构测试文件。对初始第七阶段基线 a9c89e218ddf594a90a9782bd3b9af395177c37a 的实际 tree/compare：A/B/C 共 3 提交、18 个变更路径，10 个生产 Kotlin 改动、424 个生产 Kotlin blob 完全未变；无文件新增/删除。
- D1：按当前 HEAD 下载源码导出 [#267](https://github.com/ttiaogou/FRDM/actions/runs/47032461575) artifact 15684615511，ZIP SHA-256 9a0f10cf3cc5a93f878d7fcdf612bc76003c7dd0ffe618ca18abd038aa2d6202。四 TXT 为 111/65/42/22 个完整源码段（240，名称唯一，逐段 SHA-256 核对全部通过）。其余 194 项按 C2 固定路径/sha 清单逐一以当前 HEAD 读取并核对 blob，无失败。对 434/434 生产 Kotlin 执行本批指定旧入口及职责关键词检索；旧 performBack/performGlobalBack、writeNext/verifySegment/verifyAndFinish、HandlerMomoSayHiSnapshotTaskScheduler/MomoSayHiSnapshotTaskScheduler 均无命中；14 个现行 Kotlin 测试同样核查，无上述名称残留。实际完整编译进一步支持无静态 Kotlin 调用者；这不是对任意反射、全部资源、动态语义的形式化证明。
- 7-01/02/09：A 改动复核覆盖 BrowseGesture receipt、同步/异步 DEFERRED 的统一局部退款、原命令和 visit/原租约/运行代次、点击源窗口与明确冲突不可被接受事件直接覆盖。7-03/10：B 删除内部旧 Boolean BACK 和旧草稿分段链，保留事实/目标确认和新发送 journal；无指定旧符号残留。7-12：B 招呼局部 Handler 已退出，AppCompositionRoot 注入 PageObservationCoordinator::scheduleReadOnlyObservation，原请求、代次和租约校验保留。7-05/11/13：AppCompositionRoot 仍唯一构造进程级恢复 manager、服务级观察及 UI 写授权；AI 与浏览注入同一 manager，写入口 READY route/恢复阻断保留；AndroidGestureDispatcher 真实平台重载继续提供 commandId；不同 checkpoint lane、测试兼容默认、独立资源/业务状态非同一权威重复。7-04/06 的保留理由不变。未发现需要新增全局 owner 的证据。上述为针对指定入口、构造点、实际差异和关键调用链的核查，不把动态 Android 时序、所有异常或未命中名称的语义旁路标为已证明不存在。
- D2：以 PP 历史固定提交 5454508c90b1f979e42287edfafca2d1ffcdf43b 对照当前 14 个 Kotlin 测试文件与 #1404 实际报告，确认三组独立历史断言尚未完整替代。本批恢复原测试断言且不新建主入口：(1) D01cCombinedExportTest 两方法迁入 RunDiagnosticsStabilityTest；多归档关联历史/去重、活动与未封存排除、独立诊断、无样本、清理保护，并新增损坏回读拒绝清理反例；(2) DeviceAcceptedInterceptionTraceTest 的 rejectedControlAndCancelledReturnKeepOneParentAndProveOnBeforeCompletion 迁入 MomoPrivateFollowUpRecoveryTest，验证生产 policy + UiWriteAuthorization、同一父租约、未知页拒写、仅一次 ENABLE/COMPLETE；(3) TemporaryContactMessageLedgerTest 的 failedSaveDoesNotPublishCountOrCheckpointProgress 保留全部断言，作为 PrivateMessagesGoldenClosureTest 主入口调用的私有辅助场景，验证写入异常不发布计数/检查点、失败后同一收据可恢复、旧持久状态仍可重建。未改变原三条入口、能力映射、现有断言、Gradle/CI、生产源码、页面指纹、手势/授权、日志入口；无新增/删除文件。三组均为生产逻辑的 JVM/文件/端口测试，不声称 Android 实体平台行为。新用例执行待本提交 CI。
- 仍待验证：OWN-21 实际 ContactMessageLedgerDataStore/SharedPreferences 写入与损坏数据边界（本批仅恢复业务账本失败隔离）；OWN-22 ImagePoolMediaStore 实际 MediaStore/SAF 导入、发布、回滚和删除；OWN-23 Android AccessibilityNodeInfo 资源寿命及兼容端口；OWN-31 配置 UI、Android SAF 最终保存；真实 MomoInterceptionTransactionController 节点识别/开关/返回链、A 批 AndroidBrowseWorkflow/招呼 Adapter 的真实平台回调竞态。现行 app 单元测试依赖 JUnit/org.json/kotlin-test，没有 Android 平台运行器；不引入未授权平台依赖或伪造等效。7-14/BGP-AUD-001/GOV-001 仍 VERIFY_PENDING/OPEN；实际缺口单列，不由测试数或文档关闭。
- D3/D4 基线验收：PP HEAD a07197aed9f9c3942393536f4608c93b90dd63fa 的 [Freedom CI #1404](https://github.com/ttiaogou/FRDM/actions/runs/47032461540) 实际 jobs：架构、动作安全及业务闭环、两 APK 构建/签名、verified APK 发布均 success；CodeQL skipped（现行 PP 策略）。实际架构日志 173 tests OK、ARCHITECTURE CHECK PASSED，无 G01A MISSING_CANDIDATE 命中；R09B 434 files/4063 functions/98 interfaces/1 单引用 private/6 重复组仍为 advisory。实际下载 [Gradle XML artifact](https://github.com/ttiaogou/FRDM/actions/runs/47032461540/artifacts/15684243402) SHA-256 7fe599704b46c5397cbd1e709ec0155bbf8e51b7ec2e174b9db09a1ee3e4e6ce，13 suite、76 tests、0 failures/errors/skipped，三条黄金主入口各 1；业务验证器 12 当前报告/13 capability groups。该结果属于本批施工前基线，新测试不得借此宣称通过。
- D5：工程源码导出仍仅 240/434（55.3%）；7-08 OPEN，workflow 修改需独立授权，C2 补取用于本次完整关键词扫描而非改变导出。5F/5G/5H 仍延期专项。真机 NOT_RUN。第七阶段尚未最终 CLOSED：本次提交 CI、实际恢复保护用例执行、上述平台边界/设备验收及最终状态核销待完成；没有新设备/日志，不宣称可正式交付。

- 批次 B：PP 基线 `2f39a8a13ee1ec05607f0333d90b22e13871ded0`；#1408 通过。E-04～E-06/5H 专项施工及证据边界见 AUDIT_REGISTER.md 对应记录。本批仅统一诊断生产者、入口/证据资源及生命周期关联；回归、构建与设备复测待本提交实际结果，不核销第七阶段其他缺口。

- 批次 C/E-07：基线 `183539022ecb11836c187872aaafa492a246621e`，CI #1411 success。共享输入分段修改及现行输入规则同步，完整施工/回归证据见 AUDIT_REGISTER.md；本次 CI 与真机待验，不核销其他待验证事项。
