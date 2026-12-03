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
| BGP-AUD-001 | 业务覆盖/高 | 固定历史来源 `19ab9864023fe459537868f44668da3e59ae2f8e`，2651项复算归类：185 ALREADY_MIGRATED、2251 MIGRATED、191 EQUIVALENT_MERGED、24 CONTRACT_CONFLICT；PENDING=0、RETIRED_APPROVED=0。主 Library TSV 写回失败，仍为旧中间状态；复算工作副本 SHA-256 `1029eb4825328f38b0f53edee64aa53f433fda01ae21b58d1d40864c9e65b221`，不得按旧表重复迁移。 | OPEN | [24项冲突清单](PP-DEV-PHASE4-CONTRACT-CONFLICTS.md) 记录正式裁决、逐项映射及核销复核。固定基线 `70a27b277607d91ea286a7f6fda97c1c34e8be5e` [CI #1452](https://github.com/ttiaogou/FRDM/actions/runs/47089774399) PASS，21项历史契约迁移范围 CLOSED（C01–C10、C12–C20、C23–C24），C11真实 Android 回调、C21混合/技术终态裁决、C22未落盘收据原证据丢失仍 OPEN；不提前改历史主 TSV 或冒充真机验收。既有第五阶段详细记录保留于[施工前固定台账](https://github.com/ttiaogou/FRDM/blob/70a27b277607d91ea286a7f6fda97c1c34e8be5e/docs/audits/AUDIT_REGISTER.md)。5.3 工程范围 CLOSED：固定提交 974982ecc371dc85bc3f642c4ea8bb2ccfd7e0df 的 [CI 47097622119](https://github.com/ttiaogou/FRDM/actions/runs/47097622119) PASS（架构、动作安全/业务、两debug APK；CodeQL/发布按条件跳过，真机 NOT_RUN）。F01–F08已处置，61个登记名额中60组可定位并验收（18组提取、42组保留）；RunSessionLifecycle第4组及F02原第4份无可定位证据，独立盘点差异留存，不虚构核销，不阻塞进入5.4。完整5.3处置见[固定台账](https://github.com/ttiaogou/FRDM/blob/974982ecc371dc85bc3f642c4ea8bb2ccfd7e0df/docs/audits/AUDIT_REGISTER.md)。5.4 第一批：原17组参数化、202处重复断言为静态候选，不等于可删除项；按相同生产调用和等价输入/期望优先复核。P04 浏览 DetailDwellScrollPolicyTest 六个原测试共8个布尔边界断言移入具名参数辅助，保留500/1999/2000/-1ms与全部原布尔组合；P06 InputOriginClassifierTest 三个原测试以独立新classifier复用 stale tap 验证（不同generation、window及时间边界，原actionId、窗口/代次、坐标、时间及期望不变）；P03 OCR 两个推荐选择测试复用相同选择调用及期望包名断言，原候选顺序、variant/id与推荐谓词不变。3组共13次原断言执行、11个原测试入口保持，未删除用例、未改业务证据映射、生产代码、规范或CI规则。5.4 第二批（第一批固定提交 d68d1f39052205396add8ecd688fa30742d7e678，[CI 47099023905](https://github.com/ttiaogou/FRDM/actions/runs/47099023905) PASS）：本批对可定位的原职责候选实施8组局部共性断言/参数辅助，P02 nickname拒绝5次、row拒绝5次（含既有3个徽章循环）；P03 歧义分类复用4次、语言选择4次、标点置信度具名表2次；P04 位置阈值6次、刷新恢复4次；P07 核心/features/application/ui依赖检查4次（原扫描范围、禁止正则及失败信息不改）。共34次原断言执行保持，独立测试声明不变；P01设备证据有不同日志与因果顺序，保留；P05图片确认与发送恢复已由assertM04dPrivateFollowUp/assertR03aSubmittedSendReturnsToInbox参数化，保留；P08各所有权检测器已有独立变异和subTest，保留。P04返回稳定性字段断言、两类启动滚动与返回决策的已有辅助保持，不将不同证据层合并。原17组仅恢复职责级数量，缺少逐组方法清单，不将现行候选强行一一等同；202处重复断言无原始位置/统计口径，尚未逐项对账，本批34次属于可复核执行次数而非202项核销数。5.4 第三批固定源码基线 c3ec9a6fdaf32bbcca568e15e72546ac7210d430，[CI 47100882479](https://github.com/ttiaogou/FRDM/actions/runs/47100882479) PASS。全仓文件树未截断，扫描45份Kotlin测试/辅助源码、9份Python架构测试共54份；采用去注释/空白、保留字符串、括号匹配的显式assert调用词法统计（Kotlin常见JUnit/kotlin.test调用、Python self.assert*；不含所有自定义辅助、尾随lambda未计入键，方法范围为最近声明近似，不是AST/运行次数）。各模块统计文件/调用/文件内同形组/额外出现/同方法近似组/额外出现：app 15/4358/459/920/155/183；business 14/6774/878/2287/450/597；core 11/1035/104/188/25/27；gesture 4/534/50/106/6/7；ocr-plugin 1/73/14/26/5/5；Python 9/1652/44/65/16/18。总计54/14426/1549/3592/657/837；不能与原202直接比较，未恢复原逐项清单。8对相邻同形断言已按原基线位置逐对复核保留：RunSessionLifecycleProtectionTest 552–553（重复清理）；RunDiagnosticsStabilityTest 1028–1029（重复保存）；BusinessMessageSessionProtectionTest 5449–5450（持续低频）；BusinessTaskAuthorityProtectionTest 253–261（重复启动）；PrivateMessagesGoldenClosureTest 1764–1766（UNKNOWN再次确认）；ReceivedGreetingsGoldenClosureTest 122–123、1675–1676（收据及返回幂等）；BusinessRecoveryProtectionTest 1259–1262（两次稳定样本）。这些均执行独立有状态生产调用，非可删除冗余。第三批实际收敛：MomoReceivedGreetingsProtectionTest 中 CardListTargetFixture 与 MomoSayHiCardListTapPolicyTest 四个场景及cardTree/node/rect词法逐行一致，第五个场景前两断言一致、主夹具另有旧时间/新代次/截断三项否决；现后者五个独立@Test均委托原夹具，每次独立构造，保留原全部执行并加强三项否决，不删除入口。AiReplyObservationRuntimeProtectionTest 两组共性终点断言（招呼未确认返回仍保留租约且无手势，两个场景；消息读取两次重试耗尽，变化/不变结构两场景）提取原类私有辅助，保留12次断言及各独立前置条件。未对其他同形断言进行逐项语义核销，剩余跨方法及同方法候选继续分类，5.4 OPEN；第三批CI PENDING，未执行真机。 5.4 第四批（固定源码基线 d32a26caebbc1e23b9134264d873de20607358e9，第三批[CI 47103729931](https://github.com/ttiaogou/FRDM/actions/runs/47103729931)仍PENDING；用户批准不等待）：Business 同方法范围原450组，第三批后以相同词法口径重扫两重点文件：AiReplyObservationRuntimeProtectionTest 170组/259额外出现（原172/262）；BusinessMessageSessionProtectionTest 62组/69额外出现。按首出现行升序固定候选编号，本批逐组回查前55+35=90组，不删除任何观察时点。AI前55组首行：282,283,289,483,484,495,572,624,667,722,728,730,1170,1197,1199,1200,1203,1225,1226,1233,1242,1265,1296,1354,1366,1401,1447,1526,1528,1672,1787,1855,1857,1866,1867,1901,1942,1965,1966,2027,2130,2146,2252,2335,2338,2339,2376,2377,2378,2384,2386,2421,2463,2467,2469。1–12启动拒绝/重连/清理幂等/诊断失败恢复；13–23收据唯一性、跨slice重放、保存失败及发送门禁；24–36交接/导航/静默等待/桌面返回/详情身份保护；37–43取消重检、旧回调及跨任务独立证据；44–55跨任务退避、原检查点、返回幂等。会话前35组首行：404,1567,1611,2199,2230,2235,2417,2487,2576,2595,2613,2685,3004,3029,3063,3248,3252,3304,3344,3413,3414,3418,3419,3573,3615,3936,3938,3985,3993,4000,4032,4033,4063,4066,4122。1–15身份冲突/历史隔离/新鲜样本/独立租约/收据与子绑定/回滚；16–35未读三态、视口变动、定位与边界、轮询及混合窗口保护。均存在中间状态输入/事件/回调/计数变化，重复期望非重复保护。仅三组可读性收敛：同方法原检查点ID与持久记录在初次失败/二次失败/恢复成功3处统一局部assertOriginalPrivateRecoveryRetained（6断言）；同方法返回等待和UNKNOWN两处统一assertSingleReturnStillUnconfirmed（6断言，初次RETURN_PENDING及后续独立检查保留原样）；未读两布尔字段四种组合统一assertInboxEvidence（8断言，原分步单字段检查保留）。9次辅助调用、20次原断言执行和全部场景/顺序保持，反向展开与原方法逐字符一致（未读JUnit布尔assertEquals等价true/false）。两文件原230+245个按@Test fun词法识别的测试声明逐项一致。第三批固定基线全仓657组未整体核销；本批两文件232组中90组已语义复核，142组仍待复核；其他Business文件按原盘点继续（216组，未重扫不作当前精确计数）。第四批CI PASS，5.4 OPEN，不虚构原202项对账。 5.4 第五批（固定施工基线 c37cacac13c961f6322359901cf08ae9bfd764cf，[CI 47104852969](https://github.com/ttiaogou/FRDM/actions/runs/47104852969) PASS；第三批[CI 47103729931](https://github.com/ttiaogou/FRDM/actions/runs/47103729931) PASS）。继续沿用第四批固定候选源 d32a26caebbc1e23b9134264d873de20607358e9 及首出现行升序编号，不因行号漂移重新计数。AI runtime 56–170 共115组，首行依次为2520,2593,2596,2598,2721,2739,2808,2955,2987,2988,2989,2991,2999,3004,3031,3036,3073,3078,3079,3113,3114,3367,3439,3515,3516,3517,3519,3639,3767,3928,3948,3949,4008,4009,4122,4130,4131,4371,4384,4385,4387,4388,4401,4402,4417,4419,4422,4423,4452,4455,4463,4465,4495,4687,4698,4699,4702,4704,4730,4793,5096,5105,5141,5177,5838,6185,6186,6207,6328,6387,6495,6520,6521,6558,6656,6659,6660,6661,6774,7970,7976,8045,8079,8107,8108,8364,8367,8477,8478,8479,8515,8624,8773,8774,8821,9025,9028,9052,9088,9090,9108,9125,9261,9266,9294,9304,9314,9928,10313,10615,10658,10722,10723,10777,10802。56–62返回及独立页面证据；63–76招呼详情身份、绑定、OCR/草稿准入及发送保护；77–92首动作Android新鲜证明、独立租约、返回计数；93–115私聊后续操作、持久收据、UNKNOWN发送/授权及回调（98含不同局部lease绑定、115含回调与外层断言，不能视为同一对象/时点）；116–134启动恢复、旧回调、身份查找与独立重检；135–150招呼归档/回调幂等、OCR忙碌及发送故障；151–162资料卡新鲜采样、返回及轮询；163–170异步超时、旧信号、模型失败及重新准入。会话保护36–62共27组，首行4319,4357,4362,4363,4369,4372,4397,4399,4501,4502,4536,4538,4632,4709,4930,4976,5044,5444,5449,5515,5909,5913,5978,5979,6015,6148,6245。36–43身份冲突、双阻断及新轮次；44–52断开恢复、未读证据及访问游标；53–55连续退避/复位、精确身份与原游标；56–62 OCR旧工作权限、回调交付、超时及重检隔离。按断言及相邻中间事件/分支/局部作用域逐组复核，必要时查阅完整片段；保守保留全部检查时点，不能把词法近似方法归属视作AST证明，也未声称逐调用生产链动态验证。两处共性收敛：runGreetingChatDetailRouteCase 六个原阶段的0 OCR/0 greeting draft断言提取局部assertNoGreetingOcrOrDraft；confirmedGreetingsListWaitsForFreshAndroidReadyBeforeFirstTraversal 两个原拒绝原因的五项断言提取局部assertFirstTraversalStillBlocked(reason)，原日志字符串、500ms及租约检查顺序不变。共8处辅助调用/22处原静态断言执行位置保留（后者原for循环两个pageSelected场景保留），反向展开逐字符一致，原230个按@Test fun词法识别的声明一致；会话文件仅审计未改。两重点文件固定232组候选的上下文复核完成（90+142），不等于动态等效验收；其他Business文件沿用216组候选待核对，其中含第三批已复核的相邻项，须去重对账，不直接作剩余未审计净数。第五批CI PASS，5.4 OPEN，原17/202历史精确对账仍缺失。 5.4 第六批固定施工基线 e450458143cc4657c7dfeb94381a5e5772726882，[CI 47105980351](https://github.com/ttiaogou/FRDM/actions/runs/47105980351) PASS（架构、动作安全/业务、两debug APK；CodeQL/发布条件跳过）。剩余Business 12份文件在第三批固定扫描基线 c3ec9a6fdaf32bbcca568e15e72546ac7210d430 至施工基线间均未变更（compare核实）；9份非零候选重扫为216组，另3份BusinessRecoveryAdmissionProtectionTest、BusinessOcrContextProtectionTest、BusinessReplyLedgerProtectionTest为0组。按首行固定复核：PrivateMessagesGoldenClosureTest 53组（321,325,327,428,438,448,603,679,835,837,1383,1390,1437,1508,1511,1549,1764,1897,1918,2298,2300,2310,2312,2321,2368,2372,2373,2671,2672,2782,2799,2800,2829,2930,2931,2932,2959,2973,3023,3033,3034,3037,3039,3041,3042,3044,3161,3230,3232,3233,3245,3313,3912；收据/未读/绑定/发送/身份/交接/OCR，1764已第三批复核）；AiReplyDecisionAndDraftProtectionTest 49组（185,2400,2401,2402,2406,2422,2528,2529,2530,2534,2617,2706,2848,3021,3182,3188,3234,3331,3484,3486,3525,3610,3613,3614,3616,3644,3709,3714,3751,3756,3825,3867,3942,3943,3944,3945,3954,4027,4059,4060,4090,4132,4238,4239,4240,4408,4453,4496,4669；模型重试/合法不发送/收据持久/分段/旧回调，185的不同异常lambda被词法误归组）；BrowseGoldenClosureTest 43组（226,248,277,1219,1939,1962,1963,1964,1965,1969,1970,1975,2005,2027,2030,2048,2049,2084,2102,2103,2133,2147,2148,2150,2196,2285,2290,2293,2312,2315,2382,2400,2403,2451,2453,2467,2537,2539,2550,2590,2596,2900,2940；图片翻页/返回/新鲜采样/恢复/旧回调）；ReceivedGreetingsGoldenClosureTest 30组（122,125,203,207,220,257,258,260,324,918,968,973,1108,1260,1261,1306,1307,1332,1333,1337,1372,1376,1405,1470,1505,1627,1648,1651,1675,1720；回执/返回/恢复/定时器/租约，122和1675已第三批复核）；BusinessRecoveryProtectionTest 27组（115,564,565,566,569,615,616,645,658,760,992,1011,1120,1148,1157,1190,1259,1436,1507,1508,1603,1629,1667,1724,1733,1784,1810；双样本/退避/事务/授权/代次，1259已第三批复核，760不同异常lambda被词法误归组）；BusinessPageObservationProtectionTest 9组（256,282,286,319,320,323,350,351,385；事件合流/有界重试/定时器）；BusinessTaskAuthorityProtectionTest 3组（199,201,253；租约/重复启动，253已第三批复核）；BusinessContactLedgerProtectionTest 1组（144；图片阈值与拦截隔离）；BusinessGestureChoreographyProtectionTest 1组（39；执行顺序与等待）。216组中5组已复核相邻断言，不重复计算，211组本次源码上下文复核；两组异常断言为不同lambda的词法假阳性，仍保留。依据同形表达式、相邻调用/事件、分支及必要完整方法片段做保守分类，不冒充AST或动态路径逐项验收；未删除观察时点。实际收敛：页面观察两个场景4处单低频计时器检查复用assertSingleLowFrequencyFallback（8断言）；恢复指纹首次与变更后各一次未验证样本检查复用局部assertFreshSingleSampleStillUnverified（6断言）；合法不发送决策两次模型阶段复用局部assertNoDraftOrSendPending（6断言，原双业务/WAIT/DO_NOT_REPLY循环、收据及计数不变）。8处调用、20处原断言位置，反向展开原文本一致，原测试声明比对一致。Business全部14份源码的固定同方法范围候选上下文复核覆盖448组（232+216，其中216含5组第三批已复核，232含1组第三批已复核；原450组减第三批收敛2组），不是448个可删除项或动态核销。剩余非Business近似同方法原207组（657-450），含第三批App两组已复核相邻项，须在原基线上对账；跨方法候选和历史17/202仍待核验。第六批CI PASS，5.4 OPEN。 5.4 第七批施工基线 7b45b498728db46fd6b90f7a4c10eda623f411ae，[CI 47107505530](https://github.com/ttiaogou/FRDM/actions/runs/47107505530) PASS（架构、动作安全/业务、两debug APK；CodeQL/发布条件跳过）。以第三批固定源码 c3ec9a6fdaf32bbcca568e15e72546ac7210d430 重扫非Business全部40份测试/辅助源码，恢复207组：App 155、Core 25、Gesture 6、OCR插件5、Python 16，均与原盘点一致。固定基线至施工基线仅MomoReceivedGreetingsProtectionTest在非Business范围发生变化，重扫其51组按近似方法名、词法键、组内数量顺序完全相同。App各非零文件按候选首行定位：AndroidPageObservationProtectionTest 5组（260,897,939,977,1082）；AndroidServiceLifecycleProtectionTest 3组（738,788,789）；MomoIdentityProfileRecoveryTest 11组（150,210,211,215,216,266,2891,2909,2929,2977,3005）；MomoPrivateFollowUpRecoveryTest 9组（116,129,132,500,518,599,1255,1555,1568）；AppMonitorObservationProtectionTest 4组（378,398,407,424）；AppEntryAuthorityProtectionTest 2组（109,112）；ReplyLedgerPersistenceTest 5组（185,319,321,384,514）；OcrProtectionTest 2组（169,178）；MomoReceivedGreetingsProtectionTest 51组（547,678,679,792,898,911,931,934,947,1047,1111,1112,1115,1135,1260,1311,1329,1390,1442,1455,1482,1487,1529,2526,2548,3199,3326,3330,3436,3747,3753,4615,4654,4764,4768,4776,4816,4866,4870,4874,4899,4924,4927,4928,4929,4930,5019,5064,5128,5131,5321）；RunSessionLifecycleProtectionTest 45组（106,107,110,167,169,218,219,268,270,315,320,324,352,366,385,388,495,548,552,555,556,610,611,612,643,654,666,689,709,739,740,742,814,836,942,956,1093,1105,1139,1140,1187,1188,1245,1303,1455）；RunDiagnosticsStabilityTest 18组（99,538,575,996,1028,1164,1180,1181,1408,1409,1412,1426,1457,1458,2292,2301,2305,2497）。App另4份AiTransportSecurityProtectionTest、MomoBrowsePageEvidenceProtectionTest、MomoPageObservationProtectionTest、TestSourceResolver为0组。Core非零：InputEventObservationTest 3（828,871,898）；RuntimeAuthorizationProtectionTest 13（60,66,236,259,280,300,375,410,470,474,477,499,503）；RuntimeLifecycleProtectionTest 2（17,38）；RuntimePageObservationTest 7（32,35,51,220,224,401,404），其余7份为0。GestureRuntimeProtectionTest 6（442,720,1122,1347,1388,2282），另3份为0。OcrPluginRuntimeProtectionTest 5（41,144,259,291,305）。Python非零：test_engineering_delivery 6（607,609,722,737,742,768）；test_lifecycle_recovery 3（261,329,649）；test_module_boundaries 2（347,395）；test_responsibility_ownership 5（228,337,477,826,1096），其余5份0。207组中RunSessionLifecycle 552及RunDiagnostics 1028已第三批复核，205组为本批新增上下文筛查范围；ReplyLedgerPersistence 514和OcrPluginRuntime 144为不同尾随lambda的词法误判，保留。其余按中间事件/操作、状态与作用域、不同输入或源码变异注入等保守分类，未证明可删的均保留；对关键片段进一步读回，不冒充逐组完整调用链或动态验收。实际收敛三组：resetInterruptionAndDestructionRevokeTaskSlotImmediately三次租约撤销检查（6位置）；preservedTaskHandoffAndReentryReleaseVisitLocalFilterEvidenceOnly两次访问过滤释放且遍历保留检查（8位置）；realHttp200BlankThenNullThenValidJsonUsesFinalDeepSeekCompatibilityOnly两次模型结果前输入/发送阻断（4位置），原分支、循环、调用顺序、期望和检查时点不变，反向展开逐字符一致。共7处辅助调用/18处原静态断言位置，原测试声明一致。Business 448组加非Business 207组共655组固定候选完成上下文筛查（原657减第三批AI收敛2组），不等同可删除项或AST/动态验收；跨方法候选仍待复核，原17/202历史精确清单仍缺失。第七批CI PASS，5.4 OPEN。 5.4 第八批施工基线 3972082f3d570fe01ea0a2314148676cd7f98442，[CI 47109754343](https://github.com/ttiaogou/FRDM/actions/runs/47109754343) PASS（架构、动作安全/业务、两debug APK；CodeQL/发布条件跳过）。全仓54份测试/辅助源码跨方法第一轮静态筛查：逐行trim，仅匹配完整单行Kotlin常用assertEquals/True/False/Null/NotNull/Same/NotSame/ArrayEquals及Python self.assert[A-Z]调用，按最近可匹配fun/def及顶层class名归组；连续组为至少2条无空行/注释间隔的完整极大连续断言块，不拆块、不跨文件、不含多行/限定调用/自定义辅助、非AST，不把同形当等效。文件内不同近似方法声明范围的单行键/连续块键数：Business 569/21（Browse 58/3、AI runtime 147/5、Session 113/4、Page 8/0、RecoveryAdmission 0/0、Authority 8/0、Private 34/1、Greeting 51/6、Decision 83/2、OcrContext 2/0、ReplyLedger 0/0、ContactLedger 12/0、Choreography 11/0、Recovery 42/0）；App 354/14（AndroidPage 17/1、Service 27/4、AiTransport 11/0、BrowseEvidence 2/0、Identity 33/3、MomoPage 0/0、PrivateFollowUp 19/1、Greetings 98/3、Monitor 4/0、Entry 0/0、RunSession 40/1、TestSourceResolver 0/0、Diagnostics 51/0、ReplyLedger 9/0、OCR 43/1）；Core 90/5（Entry 0/0、NodeDiagnostic 2/0、AccessibilityEvent 0/0、InputEvent 12/3、NodeInspection 4/0、Overlay 1/0、NodeQuery 15/1、DiagnosticPolicy 22/0、RuntimeAuthorization 17/0、RuntimeLifecycle 3/1、RuntimePage 14/0）；Gesture 44/2（Dynamics 6/0、Geometry 7/0、Horizontal 0/0、Runtime 31/2）；OCR插件13/0；Python 26/0（AI1、Engineering3、Entry2、Gesture1、Lifecycle8、Module2、Observability7、Page0、Ownership2）。总1096/42，两列重叠不能相加。实际完成5个连续块候选复核及额外完整场景等效证明：MomoIdentityProfileRecoveryTest固定65–114与MomoChatListSessionPolicyTest四个同名方法逐字符相同（首组1030–1045、冲突1278–1288，其他两个以同名定位），统一文件私有无状态verify方法，原组合入口及四个独立@Test保留；8处调用/18处原断言位置（包含两组连续块以外的徽章与火花检查）；InputEventObservationTest 196/572/661/750/772共5个独立来源判定场景复用assertTargetControlFeedbackDoesNotYield，15处；OcrProtectionTest 1130/1291复用assertAmbiguousMessagePreservedButNotAiEligible，8处，原独立输入与循环内批次否决不改；ReceivedGreetingsGoldenClosureTest 795/823起完整四样本序列复用assertChangedFingerprintAndStageNeedFreshProof，8处，共享manager与独立fixture分别保留，主lane额外断言保留。17处辅助调用/49处原静态断言位置，反向展开逐字符一致，原测试声明逐项一致，未改生产/架构检测/证据映射。其余37组连续块及1096单行候选中的未审计范围待后续核对（两列重叠；不得简单扣减单行数），跨文件及多行未覆盖范围须明确另行判断。原17/202历史清单仍缺失，第八批CI PENDING，5.4 OPEN。 C11/C21/C22及5.3盘点差异不动，5.5–5.7待施工。 T03-01：仅在 PP-DEV 基线 fafa3ebfbe0a1442cce5ce33a6432d35c75f374d 分离本地 OCR 条件表达式与行为保护；保留状态/回调顺序、预算常量、Service/ORT/Host/业务接线。隔离 Kotlin JVM 的9项行为检查在原实现、等价改写、恢复版均通过，9种退化均被拦截（非完整Gradle/Android验收）；分支CI待验证。跨版本OCR实现同步及剩余接线等效性仍为REVIEW。 |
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
