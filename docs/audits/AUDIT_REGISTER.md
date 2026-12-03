# AUDIT_REGISTER — PP 持续审计台账

仅维护尚未核销的问题、候选、限制与待验事项；规则见[持续架构治理规范](ARCHITECTURE-GOVERNANCE-POLICY.md)。本表不授权施工。原始核查基线 `7000ed094517d7ae1236d836ecae0f34e2c1fdd2`；收敛前全部记录、历次修复证据及既有核销依据见[收敛前完整审计台账](https://github.com/ttiaogou/FRDM/blob/4dddea282444646bb7a6df8b59f0b0353488b690/docs/audits/AUDIT_REGISTER.md)（固定 SHA `4dddea282444646bb7a6df8b59f0b0353488b690`）。本轮去流水化前的完整记录见[固定提交原件](https://github.com/ttiaogou/FRDM/blob/3f6d03be42011755c23f07d506bca4d0a8aeaa3e/docs/audits/AUDIT_REGISTER.md)；日常任务按 AGENTS 豁免，不入账。复发沿用原编号；已核销事项见[核销索引](AUDIT_CLOSED_INDEX.md)。

状态：CANDIDATE 待证实；OPEN 待处理；RETAINED 已分类保留；LIMITATION 已知限制；DEFERRED 延期；IN_PROGRESS 处理中；VERIFY_PENDING 待验；REOPENED 复发；CLOSED 已核销并退出当前台账。旧事项的证据和状态原样保留，不因本次 CI 自动关闭。证据基线及完整历史叙述见上述固定版本。

## 遗留及文档事项

| ID | 分类/等级 | 证据与影响 | 状态 | 后续处置及关闭/复核依据 |
| --- | --- | --- | --- | --- |
| R09G-G01 | 可达性/中 | showNodeMoreMenu 单引用；R09-B1 清理触发两项悬浮菜单契约失败，已回滚 | RETAINED | 另行授权真实可达性及 UI 契约审计；验证旧测试，不凭单引用删除 |
| R09G-G02 | 历史占位/低 | GesturePolicyPort.kt 无声明占位及六个 main、两个 test 失效排除路径；非活动实现 | RETAINED | 保留冻结配置/原测试；精确证明后独立授权处理，不宣称节省 APK |
| R09G-G03 | 相同方法体/低 | 七组 recycle、clear、getOrCreateKey、sha256、reset、bool/int、intersect；不同生命周期、存储、密钥域、APK、lane、类型或 S0 | RETAINED | 保留原分类，若有新证据才复审语义；不强行合并 |
| R09G-G04 | 接口/中 | ChatPagePort 42 方法、fixture fallback、跨 owner 薄委托及诊断归档；尚未证明无效 | CANDIDATE | 逐实现/调用/默认契约、锁与副作用审计；独立授权，行为回归 |
| R09G-G05 | 结构风险/中 | 11 个大文件 advisory；详见 R09-G §6 | CANDIDATE | 按职责、状态与链路评估，不按行数拆分；不是硬错误 |
| R09G-G06 | 缓存与异步/高 | 同联系人跨 visit 新鲜度、已离开定时令牌门禁的回调；跨联系人问题已修，仍依赖现行代次/路由/租约。2026-12-01 故障记录还显示 OCR Binder 返回约 16 秒后结果已过期；MomoChatMessageOcrProcessor 在交付前重新检查原观察有效性并拒绝失效结果，本次仅补充耗时/有效性日志，发送收据事务失败时保留运行时消息锚点和确认 ID供幂等重试 | CANDIDATE | 保留代次、路由、租约和页面/会话新鲜度门禁；通过 PP CI 检查结构化时延日志，再基于真机日志决定是否需专项性能修复 |
| R09G-G07 | APK 体积/中 | R09-G 普通 5595612 / 精简 5593806 bytes，差 1806 bytes；DEX 变化不等于 APK 变化 | OPEN | 独立打包分析，记录实际 APK 内各项大小；不得用外层 ZIP 比较 |
| R09G-G08 | 签名与隐私/高 | debug 签名只保证同 run 配套；debug 日志可能含聊天正文 | LIMITATION | 使用授权会话、脱敏日志；正式签名/隐私专项另行授权，勿视 debug 为正式发布 |
| R09G-G09 | 真机/高 | F01–F12 均 DEFERRED/NOT_RUN；用户独立验收 | DEFERRED | 按 R09-F 原场景记录设备、版本、配套 APK、行为和脱敏证据；通过后才关闭 |
| GOV-001 | 职责覆盖/中 | OWN-13/21/31/32 部分建档；全仓方法、状态字段及语义重复未穷尽 | CANDIDATE | 后续按职责、调用链、读写者与生命周期补证，禁止把未核查标已验证 |

## D01 专项事项

| ID | 分类/等级 | 证据与影响 | 状态 | 后续处置及关闭/复核依据 |
| --- | --- | --- | --- | --- |
| D01-001 | 导出/高 | OWN-31/32：独立节点 ZIP 入口与专属事务、createArchive 已退役；D01-B 修复提交 CI 46142186044 success | VERIFY_PENDING | 真机入口检查 |
| D01-002 | 缓存/高 | D01-D3：用户专项授权后精确移除 S0 Service 的旧读取及清理引用，退役 LatestAccessibilityNodeDump；实时可视化快照、MonitorStore 摘要及历史归档保持独立职责 | VERIFY_PENDING | 新提交完整 CI、真机切换目标及清理 |
| D01-003 | 缓存/高 | D01-D3：删除 MomoSocialAdapter 专属 onNodeTreeSnapshot 回调及 CompositionRoot 旧缓存接线；正式 sampleStore.recordNodeTree 原文保留 | VERIFY_PENDING | 完整 CI、真机采集归档 |
| D01-004 | 入口/中 | D01-D3：删除旧手动采集、单节点高亮、单窗口布局及旧清除广播；保留现行三个全局可视化广播；App main 235 文件扫描无其他发送者 | VERIFY_PENDING | 全模块引用门禁、完整 CI 及真机 |
| D01-005 | 接口/中 | D01-D2：旧检查器及其专属 Port、BoundsMap、TextFormatter 共四文件退役；App main 239 文件引用仅四文件互相依赖；两项旧展示测试迁移至当前悬浮快照链 | VERIFY_PENDING | 全模块引用、完整 CI、真机；现行同步搜索与退役对话框 160ms 异步防抖不等价，性能需独立评估 |
| D01-006 | 导出/中 | 独立节点 ZIP SAF 请求码、临时文件及保存回调已精确移除；CI 46142186044 success | VERIFY_PENDING | 真机回归 |
| D01-007 | 调度/中 | D01-D3：保留 AndroidMonitorPreviewScheduler 350ms 防抖、自动串行扫描、运行门禁、MonitorStore 摘要；仅移除旧手动分支与旧缓存回调 | VERIFY_PENDING | 完整 CI、动态浏览监控及生命周期真机复核 |
| D01-008 | 导出/高 | D01-F：用户确认主界面及悬浮入口仅显示一个综合导出 ZIP；已退役诊断专属入口、采集归档选择及专属确认；原统一打包、已封存范围及异常证据保留 | VERIFY_PENDING | 新提交完整 CI；真机核对单按钮、活动采集处理及综合内容 |
| D01-009 | 兼容/高 | D01-C：组合范围保留旧关联诊断报告兼容；未关联历史仍要求 diagnostic_manifest，active/finalizing 排除和删除保护不变 | VERIFY_PENDING | 新组合范围测试及完整 CI |
| D01-010 | 遗留/中 | D01-D1：同一基线分批扫描 App 239 个 main 源码及资源，createBatchArchive 仅见定义；旧两项单测已迁移到唯一 createExportBundle，生产仅删旧方法 61 行 | VERIFY_PENDING | 新提交全模块引用检测、单元测试及完整 CI；不宣称动态可达性穷尽 |
| D01-011 | 交互/中 | D01-F：综合导出唯一入口保留隐私提示、确认、活动采集封存选择、取消及失败保留、回读校验后清理；移除旧归档选择专属提示 | VERIFY_PENDING | 新 CI；真机导出、取消及失败验证 |
| D01-012 | 导出/中 | 原节点 ZIP 默认优先手动缓存而非时间最新；相关方法已移除，CI 46142186044 success | VERIFY_PENDING | 随 D01-001 真机验收 |
| D01-013 | 生命周期/中 | GlobalNodeLayoutVisualizationUseCase.show 在 visibleNodeCount == 0 或 overlay attach 失败时 latestSnapshots 已赋值；层级入口仍可读取。可能是允许独立查看层级的有意行为，需明确契约及真机复核 | CANDIDATE | 独立评估失败后层级可用性、窗口及临时文本生命周期；不在 D01-D4 改生产行为 |
| D01-014 | 遗留/低 | D01-D4 CI 46148339153：NodeCaptureSource 仍供 NodeInspectorValidationReport 使用并有测试；NodeBoundsHighlightPlanner 仅见自身及单测。Gateway 实际调用 NodeTargetResolver.resolve；NodeTreeIndex 有 Momo、归档、定位等生产引用，后二者保留 | CANDIDATE | 前两组需独立语义、API 契约审计及删除授权；不扩大 D01-E 范围 |

## R10-A 真机故障与子事务审计

| ID | 分类/等级 | 证据与影响 | 状态 | 后续处置及关闭/复核依据 |
| --- | --- | --- | --- | --- |
| R10-001 | 拦截/高 | 2026-11-28 用户诊断：进入 ChatSettingActivity 后持续 INTERCEPTION_SETTINGS_IDENTITY_UNCONFIRMED，UNCLASSIFIED；OWN-20/04/07。基线 c0d3f2cb8f98160fe5d394a131025936fa53b8c5，控制器在 setting_layout_harass 已匹配后仍要求 tv_user_name 与原标题一致 | VERIFY_PENDING | R10-A 移除设置页用户名要求；现有行/开关证据复用到父路由，开关确认和返回原会话保留；新 CI、F08/F09 真机验证后关闭 |
| R10-002 | 图片/高 | OWN-19/04：基线 c0d3f2cb8f98160fe5d394a131025936fa53b8c5，选图/发送已经使用 ownedSelectionTarget/ownedSendTarget，子页面归属却可能只接受完整相册壳/selector；遮挡后的 chat detail 分类可先于子证据 | VERIFY_PENDING | 复用原有按阶段目标证据及当前窗口检查；无真机复现证据，属于源码确认的潜在阻塞路径，不改图片选择、发送、失败重试或计数算法 |
| R10-003 | 诊断/中 | 用户故障采集没有设置页节点证据；AI 普通节点样本和全局运行诊断生命周期不同。OWN-30/32，基线 aa68a9894146bab0d83a5cc6b7ff19ade398ed23 | VERIFY_PENDING | R10-B 复用现有统一观察/子事务失败通知和诊断 FIFO writer；异常结构 JSON 独立 16 份、每份 128 KiB，去重与原封存/保留/综合导出复用；完整 CI 和真实设备故障取证待验 |
| R11-001 | 私聊边界/中 | 用户照片显示动态加热系统入口带红色 1 徽标，无普通时间戳；22:24:23 日志 seq1431 私人未读=0、未分类=2、全体未读=1；随后向下滑动，seq1477/1481 才出现已读边界候选。照片时间不同，原行无文本证据，不能唯一关联。fa6c3b76d23e237d4c79eb1d2ccfef8776f18b68 分类器确实缺少该系统名称；OWN-09/23 | VERIFY_PENDING | R11-A 仅补系统精确名称；复用既有 SYSTEM_ENTRY 边界 READ 投影，原徽标、未读账本、其他未分类保护及两次稳定确认不变；CI/设备复测后关闭 |
| R11-002 | 诊断/高 | 22:22–22:24 真机诊断 WARN=169、incidentCaptured=16、incidentRejected=153；64 条正常滚动误被固定 UNKNOWN 说明触发；正常窗口就绪、入口观察及未匹配导航也占槽。OWN-30，基线 a8dbf9f0e62f34db9819868db9fabc77b657d3c4 | VERIFY_PENDING | R11-B 精确识别正常 legacy 生产者记录，保留真实 WARN/ERROR/FATAL、显式声明级别及原始日志；原事故预算、节点证据及存储不改，新 CI/真机待验 |

## L10-A 私聊已读边界与遍历耗尽

| ID | 分类/等级 | 证据与影响 | 状态 | 后续处置及关闭/复核依据 |
| --- | --- | --- | --- | --- |
| L10-001 | 私聊边界/高 | OWN-09；PP 17a443a049af28f3f0ac1056b1cf966d72fc99c8。044721-403 真机 seq879/886/888/892/902：仅一个列表视口、4 个 READ 私聊、末尾裁剪系统行，未经向下搜索直接确认已读边界和顶部，零人 TRAVERSAL_EXHAUSTED。实际集合行数/滚动方向未写入导出，不能据此证明下方确有未读。 | VERIFY_PENDING | 现有 executor 对已知非完整顶部增加下方证据准入；未观察未读时沿用原向下定位/物理边界复核，遇到明确未读继续原 READ suffix；旧空扫描在已知部分顶部须重证起点，原未完成记录保留。新 CI、真机多轮待验。 |

## L10-B 收到招呼入口卡片导航恢复

| ID | 分类/等级 | 证据与影响 | 状态 | 后续处置及关闭/复核依据 |
| --- | --- | --- | --- | --- |
| L10-002 | 招呼导航/高 | OWN-04/05/07/08/10/23；PP 8684459c186310d154ee89900b3c0312f89e3238。044609-018 seq1121、1138、1146、1163/1164/1166：入口派发后列表宿主、卡片出现，非直接 CHAT_LIST→NON_CHAT 导致 PAGE_ROUTE_CHANGED，已有点击被 ROUTE_WAIT 阻断；044721-403 seq970/971 再现。手动退出后列表可接管。 | VERIFY_PENDING | 复用原入口导航阶段和限定期限；精确卡片控件/窗口证据仅作为同任务卡片过渡及已有招呼恢复的业务证据，原列表指纹不变。统一双快照、Android READY、租约、恢复确认及新鲜卡片复核通过后续接原导航，不重置列表账本。新增宿主→卡片→列表、暂缺证据、同卡片双样本及确认时变化的 runtime 回归；CI/真机待验。 |

## L10-C 两人配额与跨任务循环保护

| ID | 分类/等级 | 证据与影响 | 状态 | 后续处置及关闭/复核依据 |
| --- | --- | --- | --- | --- |
| L10-003 | 配对任务/高 | OWN-09/10/12；PP 8f838c9a828ef38353167fb78b2e3da70c650a91。044609-018 seq251/955/1058：详情身份准入、发送确认、列表恢复完成，却无 PRIVATE COUNT；源码仅接纳未读来源行，明确排除 observedBusinessAdmitted。044721-403 seq520/815/817 招呼两次配额正常，seq847 private=null，seq902 私聊报告耗尽；单视口不证明全局无未读。 | VERIFY_PENDING | 真实 AI 确认发送且独立详情身份/当前租约/窗口/未完成访问证据通过时复用同一收据；原检查点落盘、列表验证、配额回调及唯一租约仍必须通过。私聊同一稳定联系人在同 slice 内不重复占用，发送收据全 run 去重；满额后成功接管才退休 slice，失败保留；异常交接/未决发送控制不得跳过配额或放行回调。新增四项组合/owner 测试，强化原详情发送回归。CI、真机待验。 |

## AI-First Runtime Observability — 新 D01-A 专项静态审计（2026-11-29）

| ID | 分类/等级 | 事实证据、已有实现及缺口 | 状态 | 后续处理（独立授权） |
| --- | --- | --- | --- | --- |
| AIOBS-001 | 观察/中 | PageObservationCoordinator 只合并 channel；各 channel 自行读快照，跨 channel 实际重复次数未测 | CANDIDATE | D01-D 统计 snapshot/window/读取时效，不能复用旧节点 |
| AIOBS-002 | 样本 I/O/高 | MomoChatSampleNodeTreeStore.record 同 snapshot 三种格式 dump/文件写入；调用栈从页面读取；主线程负担未实测 | CANDIDATE | D01-E 测线程及性能/消费者，禁止直接删格式 |
| AIOBS-003 | 缓冲/中 | RunDiagnosticsManager.recentEvents 是按条数限制的单 deque；尚非关键/高频双缓冲 | OPEN | D01-E 在现有 owner 内设计分层有界机制 |
| AIOBS-004 | 关联/高 | run/task/trace/action 已有；跨通道 observation/capture/parent 实际覆盖未穷尽 | CANDIDATE | D01-B/C typed contract 与生产者/消费者映射 |
| AIOBS-005 | 现场/高 | captureAnomalyPage 异常触发后重取窗口快照；尚缺明确 PRE/AT/POST 和 captureDelay 语义 | OPEN | D01-C、D02-B/C 标注证据时效和窗口代次 |
| AIOBS-006 | 背压/高 | 已有有界 FIFO writer 和 incidentQueueRejected；队列满时关键证据保真未验证 | CANDIDATE | D01-E/D02-A 有界关键证据保留，不做主线程同步兜底 |
| AIOBS-007 | 总预算/高 | 日志、样本、图片、保留异常各自配额；跨所有根目录的总盘上限需核验 | CANDIDATE | D03-A 整体磁盘容量与长期压力测试 |
| AIOBS-008 | legacy 分级/中 | toEvent 依赖旧文本推断；用户历史 R11-002 的部分 INFO/WARN 误判已修，**不是新故障** | CANDIDATE | D01-B typed 来源迁移并复核 R11-002，不重复立项 bug |
| AIOBS-009 | 进程中断/中 | 恢复前次运行已有；未落盘的 recent ring 在异常强杀时可丢失 | CANDIDATE | D03-B 检查点与恢复完整性 |
| AIOBS-010 | 隐私/高 | 结构化节点不含文本、日志已规则脱敏；OCR/原截图/样本/导出敏感数据边界未穷尽 | CANDIDATE | D03-D 数据分类与导出安全 |
| AIOBS-011 | 读取目的/中 | 监控 preview 350ms 去抖与业务新鲜观察同时存在；是否真正可复用未证 | CANDIDATE | D01-D 量化后保留合法新鲜读取 |
| AIOBS-012 | 诊断开销/中 | 日志文件异步写，但 caller 做字段提取/限额编码/同步锁；延迟分布未测 | CANDIDATE | D01-E StrictMode、线程追踪、P95/P99 |

## BGP-02 冻结与施工文档复核（2026-11-29）

| ID | 类型 | 证据与影响 | 状态 | 后续动作 |
| --- | --- | --- | --- | --- |
| FRZ-001 | 冻结/高 | BGP-04 将全部已审计历史字节/逆向测试移出正常发现与阻断链，取消历史工作树门禁，保留业务、安全及架构检测 | VERIFY_PENDING | 核验本次 CI 与业务报告；实际设备验收不足单列，不恢复机械冻结 |
| FRZ-002 | 文档/中 | BGP-04 替换前序冻结解释，历史记录及原件完整性不设施工阻断 | VERIFY_PENDING | 核验现行施工入口及 CI |

## BGP-04 业务能力保护复审（2026-11-29）

| ID | 类型 | 证据与影响 | 状态 | 后续动作 |
| --- | --- | --- | --- | --- |
| BGP-AUD-001 | 业务覆盖/高 | 历史固定来源 `19ab9864023fe459537868f44668da3e59ae2f8e`，2651项身份；原最终分类工作副本未恢复，历史185/2251/191/24汇总不伪造逐项状态。最终固定基线 `d3ad0f2c131e7d518aa5e5ba7066f19d05bff4c0` [CI 47160969105](https://github.com/ttiaogou/FRDM/actions/runs/47160969105)：286 Python、2406 Kotlin全通过，三黄金入口、13组业务证据、25项手势、两debug APK通过，CodeQL/固定签名/发布条件跳过，真机NOT_RUN。施工六三处招呼导航修正已验；10个取消独立执行入口承接目标全部PASS（4个runtime原方法仍在黄金入口执行）；补回7条历史映射后2648/2651关联现行执行身份，3条仍缺完整目标。历史身份关联不等于全部语义等效。 | OPEN | 原始2651项及旧证据保留于[固定施工六记录](https://github.com/ttiaogou/FRDM/blob/d3ad0f2c131e7d518aa5e5ba7066f19d05bff4c0/docs/audits/AUDIT_REGISTER.md)与其指向的Library三份补充台账。最终增量 `phase7_historical_delta.tsv` SHA-256 `a8cb45734421b204b3075c576b269cb250ace8785e92bc68ae698bed5afd9fcc`，复验包 `PP-DEV-phase7-final-verification.zip` SHA-256 `d518bebb135d1ea26ad24d2289235fd693d11295ce195062b14fbf934c650f89`（交付附件，不新增仓库测试框架）。新关联：原顶层观察路由→VerifiedTopLevelRouteBoundaryTest同名方法；原整数编辑→ConfigurationEditorInputBoundaryTest同名方法；eventBurstDoesNotCreateAQuietPeriodTaskGate、unknownInteractionDoesNotStartManualHandoffEscalation→threeUnknownClicksDoNotTriggerTaskProtection；unknownPageEventsDoNotChangeTheCurrentTaskLease→unknownStartupPageEventsDoNotCreateLegacyHold；bothDirectionsProduceBoundedContinuousCubicGeometry→bothDirectionsStayBoundedAndMeetMinimumDistance；invalidConfigurationIsRejectedAndSeededGeometryIsRepeatable→invalidConfigurationIsRejectedWithoutFallbackGeometry及seededHorizontalGeometryIsRepeatable。3条剩余VisibleDraftFlowTest：runtimeResetAfterFirstRetryCancelsSecondRetryWithoutAStaleDraft、secondEmptyRetryCancelsIfUserEditsComposer（已批准单次重试，历史第二次排程不可达；现行唯一排程取消保护通过，原时点/完整断言未核销）；technicalModelFailureEmitsOnlyUnsentFailureAndDefersAfterTwoAttempts（原repository夹具preSendFailures及完整契约未证实等效）。保留[24项冲突](PP-DEV-PHASE4-CONTRACT-CONFLICTS.md)原21项局部核销、C11直接Android回调、C21混合及技术终态裁决、C22原证据丢失独立OPEN。OCR跨版本接线REVIEW；5.3 F02第四份/初始化第61组、原17组/202处精确对账与未证明的5.4候选保留原边界，不恢复重复盘点。最终性能Python103.090→27.477秒、Gradle157→70秒，实际测试6进程、缓存64/100，原有工程门禁通过。6种隔离生产组件退化（9个探针失败且恢复通过）及13项报告门禁退化均阻断；完整现行Runtime变异未运行、真机NOT_RUN，维护工时未量化；不关闭BGP-AUD-001或将验证结果扩大到未证明的全部契约。 AS-A：第一批 `12400b5` [CI 47170624571](https://github.com/ttiaogou/FRDM/actions/runs/47170624571) SUCCESS；第二批在 B03 原文件补生产工作流详情/Back/列表位置/下一轮滑动规划的组件证据，B01/B02 原黄金调用方法补真实消息入参与运行配额断言，现行证据映射已更新；第二批 [CI 47172398338](https://github.com/ttiaogou/FRDM/actions/runs/47172398338) SUCCESS。仍非完整生产卡片打开/图片翻页/平台动作闭环，人工拼接替代、完整 Runtime 退化和真机未核销。 AS-F 连续批量验证（基线 `56c525e583c8eb49732c13f379edd4defd596083`，[CI 47174497563](https://github.com/ttiaogou/FRDM/actions/runs/47174497563) SUCCESS，实际下载 artifact 15757749782，287 XML、2407 Kotlin 用例、0失败/错误/跳过，三黄金入口及 AndroidBrowseWorkflowReturnTest PASS）：10份 Git blob 一致源码，配额类从完整文件提取，消息枚举从现行源码提取；隔离27个用例（26个现行等义提取、1个临时空收据探针），正常27/27，新增12个独立组件变异含EQ01均编译成功、15次目标断言失败、0非断言错误，恢复27/27。两轮累计19个不同组件变异中18个被现行等义提取测试拦截、1个仅被临时探针拦截；不等于全工程漏检或完整黄金变异率。EQ01仅对初次空前序快照提前稳定：保留首帧 assertFalse(state.isStable) 时失败，隔离删除后正常/退化均27/27通过，故不得据其他稳定性断言删除该条（仅提取范围反证）。证据包 `PP-DEV-AS-F-continuous-evidence.zip` SHA-256 `2b4d4f1ebe0026080db71e156085b797cccc7545a5d678995373dc769312f94f`，含前轮证据、生产源码、差异、执行日志、矩阵及实际CI报告。M01/M02/M04/M05/M06/M10只取得组件级局部证据，M07完整未执行，所有完整黄金Runtime变异、AS-A新增断言变异、全面收敛等效及真机仍未核销；容器无Gradle/Android SDK且GitHub DNS不可达，无可用隔离完整工程执行通道。不授权删除断言；专项OPEN。 AS-F 完整工程首次变异 [CI 47178795253](https://github.com/ttiaogou/FRDM/actions/runs/47178795253)（执行快照 `3538656db8edf6512f2fa16b85adcf0ded05f9f2`）：13个正常及恢复均PASS，10个目标断言拦截（M06为间接调度条件失败），M05/M08 SURVIVED，M10因回调空队列 IndexOutOfBoundsException INVALID；EQ01移除首帧 isStable 断言后40个选定测试仍有2个拦截（原3个），与此前提取实验边界不同，非全量等效。临时 Job 与固定名单门禁冲突，原配置已逐字节恢复；[正常 CI 47179087075](https://github.com/ttiaogou/FRDM/actions/runs/47179087075) SUCCESS。此次仅在既有 B01/B02 Runtime 方法增加首次普通列表样本仍保留招呼租约/禁止返回确认/保持配额的直接断言，在既有 B03 Android 工作流方法增加连续相同错误位置及回调存在性断言；不改生产代码、不删现有断言。M05/M08/M10及EQ01扩展验证 PENDING；专项独立临时工作流，不改原CI配置，执行快照保留后撤除临时文件。EQ01仍为候选，不授权退役。 AS-F 复验 [47182762795](https://github.com/ttiaogou/FRDM/actions/runs/47182762795) SUCCESS：M05/M08/M10 正常/恢复PASS，退化目标断言FAIL（M05含间接日志门禁，M08错误位置推进、M10缺少后续回调）；EQ01/EQ02 business+app 全1981用例，隔离移除首帧isStable断言后仍分别3/4个拦截（原4/5），仅两种变异等效，保留候选不退役。正常[47182868571](https://github.com/ttiaogou/FRDM/actions/runs/47182868571) SUCCESS，临时工作流撤除。AS-A 收尾（基线 `b6721539638e8e88d3dea291763ffe48b73435b1`）：三黄金入口保留实际Runtime调用及独立组件断言，移除人为拼出的成功字符串，将组件契约直接断言且明确不冒充单次业务轨迹。B03 AndroidBrowseWorkflowReturnTest 保留原详情回归，并增加从已验证滚动边界进入真实卡片选择、窗口绑定点击、两张图中唯一合法翻页、完成回调不计数、旧序号不推进、新序号确认后Back、返回位置复核及下一轮滑动规划的同一生产工作流回放；平台证据由夹具提供，不手工推进业务阶段。原用例及证据映射身份不变，未新增测试文件或生产改动；CI PENDING、此次改动后代表性退化复验PENDING。私聊与招呼仍为多个生产组件/Runtime测试的组合，不是同一事务贯穿真实模型与Adapter；浏览尚未从首次列表滚动开始、未实际打开第二卡片、真实设备NOT_RUN；不得宣称完整端到端等效，AS-A保持待验。 AS-A 收尾 [CI 47185127989](https://github.com/ttiaogou/FRDM/actions/runs/47185127989) SUCCESS；AS-A 全部端到端及新图片链路退化证据仍保留原缺口。AS-B 第一批（基线 `4c816c369cab3cccebd1fe2e2cbbd4c71b7688fc`）：仅退役 `FeedReturnStabilityTest.firstMatchingSnapshotIsNotEnough` 中首帧 `assertFalse(state.isStable)`（保留 lastSnapshot、stableSamples 两个输出断言及独立用例）。依据固定 [CI 47182762795](https://github.com/ttiaogou/FRDM/actions/runs/47182762795) EQ01/EQ02 全1981用例保留/移除对照，分别4→3、5→4个拦截，生产 `FeedReturnStability.kt` blob `1b763f9ed76b6517e3fefe4d931f22bd653db058` 未变；承接 `BrowseGoldenClosureTest.readsObjectPagesImagesConfirmsReturnAndContinuesNextObject`、`AccountBrowseManualRecoveryTest.detailToDynamicsReturnRejectsHomeWrongPositionAndSingleFeedFrame`、`AndroidBrowseWorkflowReturnTest.detailReturnRequiresFreshMatchingFeedBeforeNextScroll`，EQ02另有 `BrowseGoldenClosureTest.changedSnapshotStartsANewStabilitySequence`。既往提取范围漏检仍为真实历史证据，当前依赖跨层持续执行，不宣称所有变异等效。原正常CI/隔离复验PENDING。私聊账本的回执返回值/持久计数、失效修订/跨联系人、重启/失败写入；招呼 journal 幂等重放、已发送/已返回、租约交接；浏览非feed、错位重置、阈值/超时及恢复的独立输入与阶段均保留，不能因相似而移除。四个Runtime黄金调用方法无独立@Test重复入口，不再次迁移。未对全部业务断言证明等效，AS-B保持OPEN；AS-F最终复验仍待。 AS-B 有限候选裁决（`d55fa4bb247813c6e1acbb42741cc0052348c6e9`）：[正常CI 47187891916](https://github.com/ttiaogou/FRDM/actions/runs/47187891916) SUCCESS（Gradle 66s、287报告、13组业务），[专项47187790630](https://github.com/ttiaogou/FRDM/actions/runs/47187790630) EQ02 完整PASS；EQ01 同一1981用例退化前4/后3拦截、仅退役目标缺席，恢复阶段独立诊断断言失败，判INVALID而非PASS。原始artifact 15767635496，`RunDiagnosticsStabilityTest.kt:1554`：模型失败日志对内部UUID执行通用PII脱敏，执行状态日志保留原UUID；数字片段符合手机号规则时关联断裂。此次最小修复日志使用既有本地UUID，注入UUID类型工厂默认仍UUID.randomUUID，现有测试以确定性含手机号形状的UUID替代随机值，并强化原非空断言为精确值；保留其他PII脱敏及全部业务、安全、发送契约。私聊共享ContactMessageLedger的回执/持久计数/阈值/修订/跨联系人/重启保护、招呼journal当前/重启及幂等重复、浏览位置/页面/稳定样本/超时/恢复均属不同输出、输入或时点，有限候选审计后保留，不继续扩张删除范围；黄金引用的4个Runtime方法不是独立重复执行入口。AS-B有限范围核销：[专项47191102109](https://github.com/ttiaogou/FRDM/actions/runs/47191102109) EQ01正常及恢复各1981/1981、退化前4/后3拦截、LOG01正常/恢复PASS且旧逻辑目标断言拦截，临时退化恢复干净；[正常CI 47191213311](https://github.com/ttiaogou/FRDM/actions/runs/47191213311) SUCCESS（Gradle 134s、287报告、13组业务，不能证明耗时降低），执行基线 `9b5136fd72ed6ed17aba9d375d2ea3c15935f3e0`。仅核销AS-B指定退化，不宣称全量等效。AS-C有限候选处置完成（不以消灭日志/反射或减少断言数量为目标）：[首批正常CI 47195272485](https://github.com/ttiaogou/FRDM/actions/runs/47195272485) 架构、行为及两debug APK SUCCESS，基线 `8072d02f997da93aa5594bfc605cdb785decf1d0`。累计24处日志驱动条件改为实际配额、租约、Back、TAP、招呼导航执行、返回确认、标题诊断落地、样本写入、草稿调用等可观察结果，原日志标记仍独立断言，原负向/顺序断言不移除；`runUntilLog` 调用65→45（首批9、本批11，另4处本批内联日志条件），私聊黄金入口辅助方法无调用后移除。C01剩余45处全部裁决保留：启动准入、未读边界、空列表、身份采集和首次/最终稳定采样23处用于精确停在尚不得执行的观察阶段；招呼配额让权、返回等待/暂停/续接、首次inbox验证、入口缺失、交接（两处无外部租约探针）、未知/资料卡/手势在途13处用于区分安全阶段；手势失败/迟到回调、恢复检查点、私聊后续动作6处用于区分不同恢复证据；草稿阻断及轮询验证/启动3处用于阻断提前推进。内联等待/日志分支余项按同一保留判据处置（恢复原因、拒绝/延期、OCR、模型失败、发送保护、现场交接的精确时点，通用pending或回执不足以区分；保持其后真实负向及结果断言）；不将日志单独宣称为端到端业务证据。C02/C03：`greetingModelFailureEvent` 从反射读四个绑定字段改为既有 `GreetingChatBinding` 类型化属性，反射调用点96→95（字段29、方法66）。剩余95处裁决保留：Runtime私有owner/延迟delegate用于获取实际单一状态与构造现场；配额pending/ready反射写保留现有participant缺失分支；sessionRunStarted及ownershipRecheck人工赋值限定故障夹具，不作为正常启动证明；scroll/list/boundary/handoff、full/region inspection、paired scheduler/retry、read/batch/send confirmation、binding/diagnostic reason、recovery/ownership门禁的私有方法直接调用用于分离特定输入、回调与失败时点；浏览delegate仅种植前置已打开/已滚动现场，后续由真实调度、手势、返回验证驱动。不得为清除这些访问公开生产状态、增加旁路或转移所有权。C04：实际配额/收据/检查点/租约/代次/页面证据/恢复状态、调度取消/容量/去重、缓存隔离/重启/资源及算法输出断言均保留，关键字扫描命中不等于无效；其余实现关联断言保留现有保护、不另行退役，非证明其均不可替代。C05：诊断的分类、隐私、关联、时序、故障证据、导出及历史设备夹具保留独立保护（LOG01继承）；不把设备文本夹具或人工状态构造提升为真机/完整链路PASS。AS-C处置结项、正常CI与本轮变更影响边界的统一退化验证PENDING，下一步AS-D；不重跑AS-B或已有效AS-F实验。AS-C最终处置提交 `b1b19f64b0ba60e48741039b280eed75ed2ea984` [正常CI 47200073542](https://github.com/ttiaogou/FRDM/actions/runs/47200073542) 架构、行为及两debug APK SUCCESS，CodeQL与发布按原门禁跳过；统一受影响退化实验仍PENDING。 AS-D有限候选处置完成：基线9个Python职责文件、286个test方法；107处按调用次数、源码顺序、字段/声明、源码读取等关键字初筛（A01=5/A02=6/A03=14/A04=4/A05=13/A06=10/A07=13/A09=37/A10=5，不等于逐断言穷举或无效数量）。D01/D04保留模块依赖与物理源码扫描(A01)、唯一状态和构造者/生命周期(A02)、统一事件入口及租约与写权(A03)、页面/窗口/身份/双快照及只读观察(A04)、检查点和代次/异步/异常恢复(A05)、手势唯一入口及校验/回调/报告门禁(A06)、策略唯一性及AI/Provider/Adapter隔离(A07)、观测证据隐私/截图/封存与唯一导出(A09)、真实报告和独立构建/交付(A10)；A08由现有相关职责守护，无授权不新增。D02同一用例`test_chatPersonalizationUsesProviderNeutralDropdownsAndModelSettingsLiveInConfigMenu`中`onCloudConsentChanged(next.apiKey.isNotBlank())`对同一未修改modelScreen的重复assert移除一次，原独立存在和顺序检查保留；其余重复文本若输入/退化/恢复阶段变化均保留，跨用例导出等重叠保护保留独立入口，不将相似性视为等效。D03在`test_entry_authorization.py`的`test_greetingFilterIsNewAdmissionOnlyAndReusesIdentityObservation`、`test_serviceIsOnlyTheAndroidEventCallbackForwarder`、`test_l10b_card_resume_keeps_original_navigation_and_write_gates`，`test_gesture_safety.py`的`test_gestureExecutorAndVisualizerShareOneValidatedCommandBoundary`，`test_observability.py`的`test_runRecordsZipExportRemainsIndependentOfTheFloatingWindow`、`test_serviceDelegatesWindowPreviewAndLogResponsibilitiesToAndroidAdapters`中复用既有mask_kotlin_non_code，所有选定顺序检查要求前置存在(0<=)及原严格顺序，防止find缺失返回-1、注释/字符串冒充执行；导出同一顺序链合为一个有界存在+严格顺序断言；招呼指纹表达式及profile调用计数允许合法空白，保留原调用者/签名/数量。`test_ai_boundaries.py`的`test_root_shares_one_registry_with_both_callbacks_and_model_path`按非注释实际调用及可变空白计数，原私聊2/招呼1不变。其余源码匹配（包括具体默认值/UI、wire key、历史退役符号、冻结式声明/调用、阶段顺序、精确计数）裁决保留当前保护：没有等效证据不放宽，不将静态字符串检查当作行为/编译器语义证明；不因存在实现绑定而扩展架构或另建检测器。未修改生产、CI工作流、准入、检测器核心或现有test方法数；本轮正常CI和AS-F仅针对变更边界的退化验收PENDING，下一步AS-E。AS-D提交 `156f707e6473e0caef144a131abb040733b08bbe` [正常CI 47202863395](https://github.com/ttiaogou/FRDM/actions/runs/47202863395) SUCCESS（架构、动作安全/业务、两debug APK；CodeQL/发布按原门禁跳过）。 AS-E有限范围必要性裁决完成（基线 `156f707e6473e0caef144a131abb040733b08bbe`；AS-A前 `b21aa3ac2fef3086b66ebfc5104fe2e609aab691` 至该基线净差异15文件=6 Kotlin测试、1生产UUID诊断修复、5 Python职责测试、1证据映射、2治理文档）。E01仅实现关联：继承C/D替换和保留裁决，不为减少数量公开私有状态、放宽精确调用次数/配置/线协议/权限等；保留余下实现相关项，非已证明全不可替代。E02因果：A已撤销人工拼接成功字符串，组件输出断言和实际Runtime调用继续保留，C累计24处改用真实观察结果，保留日志独立要求；组件人工前置/回调注入只证明受控边界，不能替代真实完整事务。E03独立失败边界：B退役首帧isStable一条仅有EQ01/EQ02限定等效；D仅删除同一不变输入的一条重复断言、合并同一导出顺序链并加存在性。其余相似断言涉及不同输入、拒绝/重试、持久化前后、代次、观察时点或调用入口，均保留，不新增退役。E04黄金门禁核对 `business_capability_evidence.json` 13能力组、3 trace_suites、3 accepted_cases身份未变；`PrivateMessagesGoldenClosureTest.readsConfirmsCountsReturnsAndContinuesToNextPrivateUser`（Runtime r04c/m04d、直接上下文/ledger/checkpoint、拒绝/恢复），`ReceivedGreetingsGoldenClosureTest.handsOffReadsConfirmsReturnsToPrivateAndCountsOnlyConfirmedGreeting`（真实Runtime发送/安全返回、双收据交接，journal及租约组件，写失败/恢复），`BrowseGoldenClosureTest.readsObjectPagesImagesConfirmsReturnAndContinuesNextObject`（Runtime分派/位置与图片进度组件，恢复写入否决）；独立`AndroidBrowseWorkflowReturnTest.detailReturnRequiresFreshMatchingFeedBeforeNextScroll`增加实际卡片选择、窗口绑定TAP、完成回调不计数、旧序号不推进、真实新序号确认、BACK与双样本位置恢复、下一滑动规划。保持所有黄金和支撑测试身份。私聊/招呼非一条完整模型-Adapter事务；浏览从已验证滑动边界开始且未开第二卡片；设备NOT_RUN；现行证据不晋级。E05最终变更对账：A移除伪轨迹并补浏览真实工作流；B退役1条及诊断UUID精确保护；C替换24处等待/1处反射调用点（45处runUntilLog及95处反射保留）；D 5文件加强顺序/格式/计数、移除1重复和合并导出顺序链，286 Python方法保留；E无测试改动、不另立文件。AS-F限定验证矩阵（在最新代码SHA固定生产blob/目标测试身份，实际源变异每个独立失败边界仅一次；正常基线同一组只执行一次，独立退化后恢复校验，必要时合并恢复正常执行；保留失败类型/差异/XML/源码及干净恢复证明；编译/异常不算目标断言拦截）：F-B01新图片流程：在`advanceImagePaging`完成回调提前记账，目标AndroidBrowseWorkflowReturnTest；F-B02新图片流程：未变化图序号误判VERIFIED，目标同一用例但不同独立边界。F-C01私聊未确认返回即计数（复用M02变异定义，仅针对已变更黄金Runtime等待边界做一次最终验证）；F-C02首次inbox样本错误交还租约（复用M05定义，仅针对已变更交接Runtime/黄金入口）；F-C03会话TAP未提交却有提交日志（新强化的unsafeSessionTapBoundsDoNotConsumeAttemptAndCanBeRetriedWithFreshSnapshot，须以真实生产提交边界注入且目标断言失败）。其余C更换等待条件仍保留原日志和既有真实结果/负向断言，正常CI已验证，历史未改变的独立保护继承，不为每个等待再发明退化；类型化读取按同属性值/同真实binding及正常CI确认，不另注入。F-D01缺少事件归一化但仍路由；F-D02招呼新准入前置身份/既有发送检查缺失（选择一条缺失前置代表）；F-D03缺少手势可视化但仍派发；F-D04导出写入/回读/清理顺序链缺失首步；F-D05日志持久化缺失但仍刷新；F-D06招呼恢复指纹调用仅出现在注释或字符串而非代码（另核对合法换行仍通过）；F-D07招呼profile实际窗口调用计数不被注释冒充（单次代表缺失）；F-D08 AI registry 实际调用计数不被注释冒充（缺失实际调用，合法空白仍通过）。D各目标为本轮实际修改的既有Python test方法，静态变异在隔离快照执行不要求编译生产Kotlin；重复删除同一表达式及导出同一严格顺序链可由逻辑/原CI/目标退化证明，无单独重复实验。继承 [47178795253](https://github.com/ttiaogou/FRDM/actions/runs/47178795253)、[47182762795](https://github.com/ttiaogou/FRDM/actions/runs/47182762795)、[47191102109](https://github.com/ttiaogou/FRDM/actions/runs/47191102109) 对未变独立边界的有效证据：M01、M03-A/B/C、M04、M06、M07~M10、EQ01/EQ02、LOG01不重新执行；M02/M05历史结果保留，仅因相关测试推进条件实际改变而列入一次最终验证，不对原快照重复运行。F矩阵为具体边界计划、非已经验证；变异锚点须实际核对并不得调整断言来通过，若不成立如实登记INVALID及证据限制，不无限增加。AS-E不改生产/测试/CI，不主动触发专项或手动重复正常CI；现有每提交自动门禁照常执行。AS-E处置结项，下一步AS-F集中验证，AS-G最终核销。 AS-A完整端到端与AS-F最终代表性复验等原未结事项保留，BGP-AUD-001 OPEN。 |
| BGP-AUD-002 | 测试维护/中 | 验证器按测试类短名及指定方法名匹配，重命名需同步映射；属于结果证据关联而非源码冻结。 | LIMITATION | 允许等价或更强测试及映射同步维护，不另设审批、哈希或固定实现门禁。 |
| BGP-AUD-003 | 历史冗余/低 | R00/R01/R02/M04 四个历史测试文件共约 2317 行，含非发现历史方法及仍有效检查；尚未逐项证明可删。 | CANDIDATE | 如后续获授权，核对引用及现行安全/行为检查，区分历史代码与有效测试；不恢复历史冻结，不凭行数删除。 |

## 招呼聊天首次绑定与导航续接

| ID | 类型 | 证据与影响 | 状态 | 后续动作 |
| --- | --- | --- | --- | --- |
| GREET-BIND-001 | 招呼活性/高 | OWN-05/07/10/23；PP `1bcc7795ebb8202799b1ff0e159e363f51c7046b`。真机 231347-653，seq2943、2946、2951–2954、2962、2977–2992：行点击及导航证据已确认，屏幕外节点正确延期绑定；区域刷新清空路径，后续路由比较失去屏幕外证明，等待耗尽后 PAGE_ROUTE_CHANGED。原判定至少自 660efd431521 存在。 | VERIFY_PENDING | 复用原只读导航来源保留逻辑，屏幕外详情不替代来源；首次绑定仅全量新鲜观察准入。保留原身份、窗口、租约、指纹、读写门禁及恢复期限；补真实 runtime/fake port 正负向组合回归，CI 与真机待验。 |

## 跨任务恢复上下文隔离

| ID | 类型 | 证据与影响 | 状态 | 后续动作 |
| --- | --- | --- | --- | --- |
| REC-ISOLATION-001 | 恢复身份/高 | OWN-04/05/07/08/09/10；PP `d137be6efa663f3a8a129d865349a608628d55fd`；231347-653 原始 ZIP SHA-256 7a0ba0cae02dec11aa915a7c0bab552e5b592d6ac12c001883685531d8fb7e85。seq743–744 私聊恢复已完成；1752–1754 新检查点 UnknownPage/VerificationStarted accepted=true 但 ACTIVE→ACTIVE；1777–1784 同；2291/2307/2953 招呼重试沿用旧私聊身份；2988–2990 新招呼恢复仍 ACTIVE→ACTIVE。Dispatcher 与 reducer 在 ResumeCompleted 后未同步退役本地身份，后续 reducer 拒绝新 checkpoint 而 manager 仍记录 accepted。 | VERIFY_PENDING | 仅真实 RESUMING→ACTIVE 成功后同步 reset 本地 reducer/dispatcher；无 active identity 的显式旧生产回调拒绝；普通业务重试按 task/run/context 匹配派发，旧私聊列表回调按原 run/action generation 隔离。保留挂起 private manager lane、持久游标和原操作权门禁。 |

## 异常取证与恢复结果闭环

| ID | 类型 | 证据与影响 | 状态 | 后续动作 |
| --- | --- | --- | --- | --- |
| OBS-CLOSURE-001 | 观测/高 | OWN-30/31/08；PP `8127168f0512c7b8710d1ca06e881aa3cfd552ee`；231347-653 原 ZIP SHA-256 7a0ba0cae02dec11aa915a7c0bab552e5b592d6ac12c001883685531d8fb7e85：2989 主事件无丢失，111 WARN、16 captured、95 rejected、12 postLimited、1 resolved、15 unresolved。seq34–186 用尽 16 WARN 名额，15 条无精确事务键；seq709 真实 recovery OPENED 未独立取证。seq34/2527/2735/2824/2946 的正常生产者文本误分类。 | VERIFY_PENDING | 精确正常文本归 INFO，不影响显式生产者 WARN 或真实失败；无事务键 WARN 最多12/16、后置窗口最多3/4，保留总32、WARN16、非FATAL28及原字节和窗口时限。拒绝计数仍如实保留。 |
| OBS-CLOSURE-002 | 导出关联/中 | incident-123 latest_evidence seq148 为精确终态；单 incident 导出原来只从 timeline 收集序号，窗口后终态可能遗漏。原导出使用 occurrences 而非 consecutiveFailures 分类；未关联的 15 条不是业务恢复失败证明。 | VERIFY_PENDING | 复用 transactionKey/outcome 验证终态身份、序号、状态；导出明确证据路径/序号/状态，选定 incident 引入可证终态引用且仍遵循时间/任务筛选；分类用连续失败数，资源指标显式报告原有缺口。缺失或错代次不推定恢复，旧存储状态原样展示。 |

## FULL-01/02/04/06：正向消息与读取准入闭环（2026-11-29）

| 编号 | 类型 | 证据及修改 | 状态 | 待验 |
| --- | --- | --- | --- | --- |
| FULL-01 | 消息归属/高 | 013447-496 ZIP SHA-256 bfb173df9215e22c001904904a744bd3bf911e3d40d8026dd95e6e66dccef465，page_018.txt 与 00003_chat_screen.png（不入仓）：Row 3 完整可见的 message_root/头像/正式消息内容外壳中只有独立 mgs_show_web/WebView 展示宿主及 cover/default 展示结构，无正式正文/媒体；Row 4 通用辅助行。用户确认两条正文。限定完整可见、完整层级、唯一展示分支、无竞争正文/媒体/候选及未知兄弟 payload，复用既有 NON_MESSAGE 归属；不是卡片类型、文字、WebView 通配过滤；其它未知结构保留。原逐行运行分类未记录。 | VERIFY_PENDING | 实际分类器、OCR 分类合并与有效序列组合测试；设备复测 |
| FULL-02 | 活性/高 | 同包 seq838–1203 五次 OCR 2/2 成功但末行未确认；共享 ChatMessageBatch 提取原 suffix 证明供 OCR 前结构阶段复用，未解决时走现有只读回退，禁止因缺失结构重复 OCR；OCR 重取发现新未知尾部亦重走原结构观察。保持发送确认路径、视觉延期和所有下游安全条件。 | VERIFY_PENDING | 私聊/招呼 runtime 组合测试 |
| FULL-04 | 诊断/中 | 原 6134–6169 拒绝早退导致 6401–6407 结构摘要无法输出；拒绝时新增有界只读行索引/枚举/有效末行诊断，复用原 onLog，不扫描节点、不记录正文/身份。 | VERIFY_PENDING | 检查导出及日志容量 |
| FULL-06 | 活性/高 | 原 6324–6332 普通列表私聊 callback=false 后无显式重检；招呼同类。仅已准入但没有草稿占用/成功终态走原有低频重检，不把未启动当成功；private recovery attempt 在草稿实际占用时复位。 | VERIFY_PENDING | 普通私聊 callback 首次拒绝后再次准入组合测试；招呼待真机 |

## FULL-03/05/07：OCR恢复续接、用户停止与异步代次隔离（2026-11-29）

| 编号 | 分类 | 源码证据与本轮修复 | 状态 | 验证与遗留 |
| --- | --- | --- | --- | --- |
| FULL-03 | OCR恢复/高 | `MomoChatMessageOcrProcessor` 的 60s 批次超时原先在唯一完成 CAS 前执行 `OcrManager.markTimedOut`，存在已完成批次的迟到超时误伤较新 Binder 连接风险。仅让胜出的超时批次隔离连接；原工作线程实际退出前保留独占批次租约。`ChatMessageReadCoordinator` 原 65s watchdog、OCR 结果代次拒绝、原会话新快照重检保留，并加入超时后新鲜结构读取及旧结果拒绝回归。 | VERIFY_PENDING | JVM/CI 组合验证待核；真实 OCR 插件 Binder 超时与恢复必须真机复核，不得推断已恢复成功。 |
| FULL-05 | 停止终态/高 | `RunSessionCoordinator` 已在清理旧业务运行时前推进运行代次；`AppCompositionRoot.onUserRunEnded` 原仅清理恢复调度与检查点，进程 `UnifiedRecoveryTransactionManager` 可能仍保留旧代次未决事务。增加显式用户运行结束通知，对现有全部未决 lane 记录 `RECOVERY_TRANSACTION_INTERRUPTED` / `STOPPED_BY_USER` 并退休；不记录虚假的 `RESOLVED`，不用于普通 Service 重连或跨任务交接。 | VERIFY_PENDING | 增加跨代次未决事务被用户停止收尾的回归；真实停止/归档关联待真机复核。 |
| FULL-07 | 回调隔离/高 | `AiReplyObservationRuntime` 的部分重试任务曾在检查旧代次/旧 visit 之前清空共享句柄。现有单一 sessionTransition 句柄通过调度令牌与现有 run/action 代次隔离；消息读取、草稿、模型恢复、准备重试先校验代次再清句柄，取消时推进代次，原定时参数与原租约/指纹/发送保护不变。 | VERIFY_PENDING | 需核实 CI 现有全量 Kotlin 回归与真机跨任务切换；不宣称已穷尽全部异步回调。 |

## FULL-10：合法模型终态完整交接（2026-11-29）

| ID | 当前实现/源码根因 | 本次修复 | 状态/验证 |
| --- | --- | --- | --- |
| FULL-10 | PP 审计基线 `ab9bbecd15b6c25c77a41c4646534e7bfffe8aa3`；`AiReplyDraftCoordinator.finish()` 对 `MODEL_BUSINESS_WAIT/DO_NOT_REPLY` 清除草稿等待，但仅对 PRIVATE 记录 visit/window 成功终态；招呼缺少同等合法无发送事实与异步通知。 | 保持唯一状态 owner；对私聊及招呼记录原 visit/window 的合法无发送终态，并通过包含 task/request/visit/window/lease/reason 的不可变事件通知现有 Runtime。Runtime 仅对当前任务和会话校验后请求原有只读页面观察；不执行 BACK、发送或配额动作。结构化日志不包含原始消息/用户 ID/会话键。复用原 VisibleDraftFlowTest 验证两业务 WAIT/DO_NOT_REPLY 与技术失败隔离。 | VERIFY_PENDING：CI/业务实际续接及真机待核；原 FULL-12（招呼从终态安全返回的消费者处理）独立保留，不因本次事件补齐宣称已修复停滞。 |

## FULL-12：收到招呼合法无发送终态消费者闭环（2026-11-29）

| ID | 当前根因 | 本次修复 | 状态/验证 |
| --- | --- | --- | --- |
| FULL-12 | FULL-10 已将 `WAIT/DO_NOT_REPLY` 终态交给 Runtime，但收到招呼消息读取分支仍把空草稿视为未完成，未进入现有安全详情返回与列表双快照消费链。 | 复用现有详情页安全 BACK、列表双快照和唯一收到招呼任务租约；新增合法无发送返回事实。列表确认后推进当前行并清理临时绑定，不写发送收据、不生成配额凭证、不消耗 2 人配额。 | VERIFY_PENDING：本地 Gradle/CI、收到招呼组件回归及真机交替运行待验证；未验证前不宣称 CLOSED。 |

## AI incident 页面截图覆盖修复 — 2026-11-30

| ID | 类型 | 当前证据 | 状态 | 边界 |
| --- | --- | --- | --- | --- |
| AIOBS-SCREENSHOT-COVERAGE | 观测缺口修复 | 原故障 ZIP 的 incident 目录仅有事件/节点树，manifest 明确 `screenshots: not_captured`；PP 当前施工加入 incident 统一截图触发、`screenshot.png`/状态文件、AI 导出引用及 3 项新增架构回归；166 项本地架构回归通过 | VERIFY_PENDING | Android 编译、CI 和真机故障包仍需确认截图实际落盘；不改变业务运行逻辑、手势、页面指纹、安全断言或导出入口 |

## R12-001：收到的招呼返回后私聊租约恢复被过渡门闩阻断（2026-11-30）

| ID | 分类/等级 | 证据与根因 | 修复与状态 | 边界/待验 |
| --- | --- | --- | --- | --- |
| R12-001 | 双任务交接/高 | 用户上传运行包的 canonical `events.jsonl`（seq 1094–1098）：招呼任务保留租约时，普通消息列表双快照验证成功（`INBOX_CONFIRMED`），随后私聊租约恢复记录 `OWNERSHIP_REJECTED` 并循环重试，直至用户主动停止。生产链 `AiReplyObservationRuntime` 已验证返回事务后调用 `claimTaskOwnership(PRIVATE_MESSAGES_TASK_ID)`，但 `receivedGreetingsOwnershipRecheckPending` 仍作为私聊 claim 前置否决；该特定已验证返回路径未解除过渡门闩。 | 仅在招呼返回事实和普通消息列表双快照均确认后，先解除该过渡门闩，再通过原私聊任务租约转交与 `RunSessionCoordinator` 页面准入；增加无敏感用户信息的仲裁日志。将门闩阻断→已验证交接可申请并取得唯一租约的断言并入现有私聊黄金闭环支撑阶段。状态：VERIFY_PENDING。 | 保留 Android READY、独立双快照、适配器返回事实、唯一 UI 租约、页面准入、原私聊遍历游标及配额；不放宽未验证页面、手势、写授权或安全断言。已加入本地测试，完整 Gradle/CI 与真机交替运行待核验。 |


## AIOBS-013：私聊首会话消息读取与 OCR 证据链（2026-12-01）

| ID | 根因证据 | 修复 | 状态与边界 |
| --- | --- | --- | --- |
| AIOBS-013 | 故障运行中未形成消息批次/模型输入事件；同一页面的节点树含标准消息列表及消息行结构，但缺少“结构读取是否调用、正式正文候选数、OCR 是否触发、回调是否过期、运行时为何无模型输入”的持久化诊断事件，无法确认零消息发生在哪一阶段。旧 incident 截图回调失败也未保留调度提交失败的具体原因。 | 沿现有 MomoSocialAdapter、AiReplyObservationRuntime 与 RunDiagnosticsPort 记录结构读取、OCR 回调及消息批次结果；仅保存状态、计数、窗口/代次和原因，不记录正文；继续执行原窗口/任务租约复核和过期结果拒绝。Android 截图协调器在主线程 post、超时 runnable 或回调 executor 无法提交时完成失败回调并释放截图可见性租约，避免等待方永久悬挂。 | VERIFY_PENDING：本提交后的 Android 编译、CI 与真机故障复验待运行。此改动补齐归因证据与截图回调失败闭环，只在唯一 message_root/正式行锚点、完整可见层级、可靠列表坐标、唯一叶级 TextView 和明确方向同时成立时补充 OCR 目标；OCR 结果仍须通过原批次与页面/任务租约复核后才能进入模型，不将节点文本单独提升为正文，也不放宽安全门禁。 |

## 底层保护规范符合性整改

| 关联事项 | 本批实现与剩余缺口 | 状态 |
|---|---|---|
| BP-001/002 | OWN-24；严格解析、全量迁移、原子替换和 UNKNOWN 保护已实现；基线 `32e726f` 的 CI 46740518728 与 ReplyLedgerPersistenceTest 7/7 实际通过。Android Keystore、设备文件系统及断电验证未执行；不得关闭 | VERIFY_PENDING |
| BP-003 / AIOBS-010 | 整任务和分段账本独立密钥域及 AES-GCM 加密，原字段/文件名、发送去重语义保留；同基线 ReplyLedgerPersistenceTest 7/7 通过（JVM 加密实现/迁移/故障保护）。Android 实际密钥、升级/降级、残留临时文件及其他 OCR/导出隐私未验 | VERIFY_PENDING |
| BP-004/009 / R09G-G06 | 主机/插件共享尺寸字节限额、FD 有界读写、串行解码、标注及图像传输所有权保护；CI 46740518728 架构门禁、主程序/插件构建及 OcrProtectionTest 5/5 通过。Android FD/解码、原生资源释放及实际性能未验；5项 JVM 测试不冒充平台输入行为证明 | VERIFY_PENDING |
| BP-005 | Host 发现/绑定/回调/唤醒/复用及 Installer 发布前签名校验已实现；CI 46740518728 的两 APK 签名检查和 OcrProtectionTest 5/5 通过（含签名集合反例）。开发签名跨构建批次持久化、安装/绑定正负向及签名轮换真机未验 | VERIFY_PENDING |
| BP-006/012 / AIOBS-004/005 | 5秒触发准入、窗口代次复核、截图缺失/写入失败/封存迟到原因已实现；CI 46740518728 R11 与 RunDiagnosticsStabilityTest 5/5 通过，截图忙碌、完成、封存后迟到及拒绝已具组件证据。故障现场实际匹配及平台回调时效未验 | VERIFY_PENDING |
| BP-007/010/011 / AIOBS-002/006 | BP-007 部分整改：启动封存等待、归档扫描、AI 配置及 PNG 编码移出主线程；MonitorStore.setRunning 同步 commit、RunDiagnosticsManager 初始化/恢复/marker 写入、LocalReplyTaskRepository/LocalReplySegmentTaskRepository 同步事务及 MomoChatSessionSampleStore 同步归档/节点写入仍有源码缺口，禁止冒充完全消除。BP-010：取消任务/滚动容量测试；BP-011：单截图 worker、FIFO 写入及封存后拒绝迟到，CI 46740518728 RunDiagnosticsStabilityTest 5/5 通过。BP-007 源码未结，BP-010/011 Android 实测未执行 | VERIFY_PENDING |
| BP-008 / AIOBS-007/010 | OcrReviewStore 256 MiB/8192节点准入、原子更新、超限拒绝且旧证据保留；CI 46740518728 OcrProtectionTest 5/5 通过（签名与4项存储组件场景）。设备外部存储原子移动、历史超限和吞吐/保留周期仍待验，不自动删除旧样本 | VERIFY_PENDING |
| BP-013 / R10-003 | 节点采集缺失原因与精确触发序列关联，封存 node_tree_status.json，AI 导出区分有效关联与缺失；CI 46740518728 RunDiagnosticsStabilityTest 5/5（含缺失状态）与架构门禁通过。真实窗口/节点权限及各种故障路径完整性未验 | VERIFY_PENDING |

## 独立未结事项与待核证据

| ID | 证据与剩余事项 | 状态 | 下一步 |
| --- | --- | --- | --- |
| M01-E2 | 详情头像不可见时身份前只读搜索及恢复准入已有专项回归，历史检查点未登记设备验收 | VERIFY_PENDING | 对照历史检查点 M01-E2，核查实际设备搜索、头像及身份采集续接 |
| L09 | 招呼入口方向连续性修复，弱观察不抹除最近确认侧；原记录未完成设备复核 | VERIFY_PENDING | 核查实际方向、边界及点击门禁；关联 L09-B |
| L09-B | 原入口点击 REJECTED 后旧导航被接管；已实施新鲜目标复核及恢复，底层拒绝原因未唯一确认 | VERIFY_PENDING | 核对真机入口点击、代次及续接；历史台账原 L09-B 补证 |
| FULL-08 | 原台账保留发送成功证据边界为独立任务 | OPEN | 审计发送确认、收据及计数；不以本轮测试迁移证明覆盖 |
| FULL-09 | 原台账保留生产完整链路组合回归为独立任务 | CANDIDATE | 对照现行三黄金闭环的实际生产路径及覆盖，确认剩余缺口 |
| GOV-TEST-A08 | 数据与通信安全分类已登记，无独立架构测试文件；网络、证书、密钥、IPC等尚未完整审计 | CANDIDATE | 按12/15分片核查现有保护及独立缺口，未经授权不建空文件 |
| GOV-DOC-LINKS | 9个历史测试路径已恢复为固定提交链接；现行等效测试映射仍未逐项复核 | OPEN | 核对现行/历史保护映射，不凭文件名认定等效；历史证据见职责表及原台账 |
| GOV-DOC-HISTORY | 历史检查点 528a4c7 曾无法按 UTF-8 读取；已从父提交恢复，损坏版本独有内容及根因未确证 | CANDIDATE | 有需要时对照历史 Git 对象；不将恢复宣称为独有记录完整性证明 |

补充已知证据（不改变上述旧事项状态）：R10-003 实际异常节点附件、路径、大小、SHA 已核验，其他容量/设备路径未穷尽；L10-001/002/003 及拦截已有部分真机正向证据，历史未覆盖分支保留待验；D01-001～012 曾通过工程门禁，仍有设备边界待验；BP-007 同步 I/O 仍有源码缺口，BP-010/011 Android 实测未完成。具体证据见[收敛前完整审计台账](https://github.com/ttiaogou/FRDM/blob/4dddea282444646bb7a6df8b59f0b0353488b690/docs/audits/AUDIT_REGISTER.md)及[收敛前完整检查点](https://github.com/ttiaogou/FRDM/blob/4dddea282444646bb7a6df8b59f0b0353488b690/docs/audits/AUDIT_CHECKPOINT.md)；本次不重新裁定其他历史问题。

[当前检查点](AUDIT_CHECKPOINT.md) · [职责归属表](RESPONSIBILITY_MAP.md) · [R09-F 真机清单](FRDM-PP-R09-F-APK-DEVICE-REGRESSION.md)
