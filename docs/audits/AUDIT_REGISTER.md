# AUDIT_REGISTER — PP 持续审计台账

初始核查 SHA：`7000ed094517d7ae1236d836ecae0f34e2c1fdd2`。本台账不制定规则、不授予施工或删除权限。[AGENTS.md](../../AGENTS.md) 为唯一施工入口。来源 [R09-G](FRDM-PP-R09-G-FINAL-ENGINEERING-ACCEPTANCE.md) §6、[G01-A](FRDM-PP-G01-A-DOCUMENT-INTEGRITY-AUDIT.md)、[G01-B](FRDM-PP-G01-B-CURRENT-DOCUMENTATION.md)、[G01-C](FRDM-PP-G01-C-HISTORICAL-DOCUMENT-ARCHIVE.md)。R09G-G01～G09 保留原报告编号并加前缀防混淆。

## 状态与维护口径

CANDIDATE 待证实；OPEN 已确认待处理；RETAINED 已分类保留；LIMITATION 已知限制；DEFERRED 延期未执行；IN_PROGRESS 已授权处理中；VERIFY_PENDING 实施待验；CLOSED 有证据已解决；REOPENED 复发。等级为治理排序建议，不是新增安全断言。每行初始最近证据 SHA 为上述基线；后续追加实际文件/方法、调用证据、影响、关联 OWN、状态、证据 SHA、验证 run/关闭证据。问题重复出现时复用原编号，历史保留项不计为确认冗余。禁止虚构验证或以绿 CI 证明所有语义无重复。无新证据不无意义改写。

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
| DOC-001 | 文档/高 | 架构说明落后于 R09-G；G01-B 更新、C 移出历史正文 | CLOSED | G01-C 架构 gate success；现行 ARCHITECTURE.md、G01-B/C 报告 |
| DOC-002 | 文档/高 | 旧单模块/共享源码目标误导；G01-B/C 区分现行与历史 | CLOSED | G01-C gate 通过；ARCHITECTURE-CONTRACTS-3.0.md、模块边界、归档索引 |
| DOC-003 | 文档/高 | 旧草稿及 OCR 准入描述冲突；G01-C 归档旧修复 | CLOSED | 文档冲突隔离，非宣称 AI 行为已全部验证；G01-C gate |
| DOC-004 | 文档/中 | 历史报告混杂现行目录；53 份历史资料已归档 | CLOSED | G01-C gate，原 blob/历史链接及索引核查 |
| DOC-005 | 文档/中 | OCR 说明重复、旧下载描述与异常文件名；G01-B 整合、C 移除重复入口 | CLOSED | G01-C gate；现行 OCR 说明与原文归档；设备离线仍待验收 |
| DOC-006 | 文档/中 | README 缺少导航；G01-B/C 补全 | CLOSED | G01-C gate，现行 README 链接 |
| DOC-007 | 治理/高 | 三份治理文档已建、AGENTS 接入维护流程；G01-F 复核 32 个职责、18 个台账编号、检查点及链接 | CLOSED | G01-E 完整 CI 46137618668 success，216 Python tests；G01-F 对 4ecfc4cab2968b8a34b18bb92873c9c7b26c745d 实际复审通过；仅关闭治理基础设施建设，不代表语义覆盖或 AI 合规已穷尽 |
| DOC-008 | 冻结保护/高 | G01-E 仅追加经授权的 AGENTS 导航；旧全文及精确新 blob 验证接入原 R01 | CLOSED | G01-E 架构 job 140956354191 三项新增测试及原检测全部通过；G01-F 复核十份正文、原清单与精确迁移，证据 SHA 4ecfc4cab2968b8a34b18bb92873c9c7b26c745d |
| GOV-001 | 职责覆盖/中 | OWN-13/21/31/32 部分建档；全仓方法、状态字段及语义重复未穷尽 | CANDIDATE | 后续按职责、调用链、读写者与生命周期补证，禁止把未核查标已验证 |

DOC-001～006 的关闭仅针对文档问题，证据为 G01-C HEAD 的 [架构与资源 gate](https://github.com/ttiaogou/FRDM/actions/runs/46136302512/job/140952260570)：213 Python tests、0 链接异常候选、硬检测通过。G01-C 完整 CI 查询时仍在运行，不作为关闭依据。DOC-007/008 关闭依据为 [G01-E 实际完整 CI](https://github.com/ttiaogou/FRDM/actions/runs/46137618668) 及 G01-F 对该 SHA 的累计差异、原冻结、归档、结构及链接复核；结项记录提交的 CI 仍须实际检查。R09G-G05 的 11 个具体文件及 G03 分类详见 R09-G；不另复制完整历史报告。

## D01 专项事项

证据基线：285c3d123d533e26aa68f3d2fab5d5b968329504（G01-F，完整 CI 46139876328 success）。D01-B 仅完成独立节点 ZIP 退役；原 S0 清单、Service、采集、监控、归档和现有可视化代码不变。D01-B 首次 CI 46140766984：架构、APK、OCR、CodeQL 通过，App 单测 961 项中 1 项失败；旧 FloatingWindowLifecycleBoundaryTest 仍要求已退役入口存在。修复只迁移该过期断言及截取边界，R01 保留原证据及新增精确逆向，修复提交 c8859f33eef335a523401aa586d6d6ca48716107 完整 CI 46142186044 success；真机仍待验，不关闭待验事项。R09G-G01/G04 保留原编号。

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

D01-C 证据基线 c8859f33eef335a523401aa586d6d6ca48716107（完整 CI 46142186044 success）。本阶段不修改节点缓存、旧广播、S0 或持久化归档格式。D01-C 完整 CI 46143262439 success（HEAD 2f5a7a4aa0325cf14cc1163ffc280f56d8d2122a）；真机待验。活动目录最终复制校验仍严格执行；旧关联诊断无删除清单时仍保留源目录。

D01-D1 证据基线 2f5a7a4aa0325cf14cc1163ffc280f56d8d2122a。D01-C 完整 CI 已通过。旧批量 writer 退役，原三范围打包、封存、回读及清理实现字节不变；全仓源码/测试/资源引用门禁新增，D01-D1 完整 CI 46144656958 success；D01-D3 未施工。

D01-D2 证据基线 080fcd17a43f919898435a720806b1d9b8440cb4，完整 CI 46144656958 success。四个专属 S1 文件明确退役，保留历史 SHA、原冻结清单、测试逆向证据；现行悬浮两界面、搜索、布局导出、旧 Service 广播与缓存均不修改。旧 Activity 专属异步过滤测试迁移为现有同步快照搜索及清理验证，不宣称线程/防抖等价；真机性能待独立评估。新 CI 待验。

D01-D3 证据基线 880aed8170612c9947caeca18e94301c9c8c089f；D01-D2 完整 CI 46145903809 success。经用户专项授权，S0 Service 仅删除旧节点广播、两个专属处理器、旧缓存引用及专属 imports/getter；原 R00/R01 manifest 不动，原 S0 旧 blob 与新 blob 均精确核验并逆向恢复，其他 S0 保持原 pin。旧缓存文件退役，四个 S1 文件仅收敛专属常量/回调/手动分支；当前全局可视化、自动监控调度、正式归档、手势和任务入口不改。原旧缓存及旧测试仅作为历史证据保留在 Python 逆向检测中。新 CI 待验，真机待验；共享 NodeCaptureSource 等候选不在本轮额外删除范围。

D01-D4 基线 8b51829fd256af52559bfba5c0549dc80a05c028，完整 CI 46147357411 success：233 项 Python 测试（D01-B/C/D1/D2/D3 专项 16 项）及全模块单元测试、Freedom/OCR APK、CodeQL 全部通过。459 个 main 源码及文本资源纳入现有全模块门禁；新增全仓 Git tracked 运行源码/配置、原始广播字面量及测试 import 复核，结果待新 CI。D01-001～012 保持 VERIFY_PENDING，真机尚未验收。

| D01-013 | 生命周期/中 | GlobalNodeLayoutVisualizationUseCase.show 在 visibleNodeCount == 0 或 overlay attach 失败时 latestSnapshots 已赋值；层级入口仍可读取。可能是允许独立查看层级的有意行为，需明确契约及真机复核 | CANDIDATE | 独立评估失败后层级可用性、窗口及临时文本生命周期；不在 D01-D4 改生产行为 |
| D01-014 | 遗留/低 | D01-D4 CI 46148339153：NodeCaptureSource 仍供 NodeInspectorValidationReport 使用并有测试；NodeBoundsHighlightPlanner 仅见自身及单测。Gateway 实际调用 NodeTargetResolver.resolve；NodeTreeIndex 有 Momo、归档、定位等生产引用，后二者保留 | CANDIDATE | 前两组需独立语义、API 契约审计及删除授权；不扩大 D01-E 范围 |

D01-E 工程验收基线 de167db5ca40c4b12dd12b541229b88434a52586；[CI 46148339153](https://github.com/ttiaogou/FRDM/actions/runs/46148339153) 五项全部 success，237 Python tests，20 项 D01 专项全部通过，Git tracked 938、runtime/config 476、test-source 279。原冻结清单与规则不改，R00/R01 实际通过；普通/精简/配套 OCR APK 成功，签名配对门禁 R09F_APK_SIGNING_PAIR_VERIFIED。D01-001～012 工程检测通过、仍 VERIFY_PENDING（真机）；D01-013/014 CANDIDATE，不宣称全部动态可达性、设备或性能验收完成。D01-E 仅更新治理记录，不修改生产、测试或构建配置。

## R10-A 真机故障与子事务审计

| ID | 分类/等级 | 证据与影响 | 状态 | 后续处置及关闭/复核依据 |
| --- | --- | --- | --- | --- |
| R10-001 | 拦截/高 | 2026-11-28 用户诊断：进入 ChatSettingActivity 后持续 INTERCEPTION_SETTINGS_IDENTITY_UNCONFIRMED，UNCLASSIFIED；OWN-20/04/07。基线 c0d3f2cb8f98160fe5d394a131025936fa53b8c5，控制器在 setting_layout_harass 已匹配后仍要求 tv_user_name 与原标题一致 | VERIFY_PENDING | R10-A 移除设置页用户名要求；现有行/开关证据复用到父路由，开关确认和返回原会话保留；新 CI、F08/F09 真机验证后关闭 |
| R10-002 | 图片/高 | OWN-19/04：基线 c0d3f2cb8f98160fe5d394a131025936fa53b8c5，选图/发送已经使用 ownedSelectionTarget/ownedSendTarget，子页面归属却可能只接受完整相册壳/selector；遮挡后的 chat detail 分类可先于子证据 | VERIFY_PENDING | 复用原有按阶段目标证据及当前窗口检查；无真机复现证据，属于源码确认的潜在阻塞路径，不改图片选择、发送、失败重试或计数算法 |
| R10-003 | 诊断/中 | 用户故障采集没有设置页节点证据；AI 普通节点样本和全局运行诊断生命周期不同。OWN-30/32，基线 aa68a9894146bab0d83a5cc6b7ff19ade398ed23 | VERIFY_PENDING | R10-B 复用现有统一观察/子事务失败通知和诊断 FIFO writer；异常结构 JSON 独立 16 份、每份 128 KiB，去重与原封存/保留/综合导出复用；完整 CI 和真实设备故障取证待验 |

本次前置 CI 46149485099 的主 APK job 下载 OpenCV/ONNX Runtime 时 Maven Central 返回 HTTP 429，架构、单测、独立 OCR 和 CodeQL 均成功；外部依赖限流，不在 R10-A 修改构建配置。

| R11-001 | 私聊边界/中 | 用户照片显示动态加热系统入口带红色 1 徽标，无普通时间戳；22:24:23 日志 seq1431 私人未读=0、未分类=2、全体未读=1；随后向下滑动，seq1477/1481 才出现已读边界候选。照片时间不同，原行无文本证据，不能唯一关联。fa6c3b76d23e237d4c79eb1d2ccfef8776f18b68 分类器确实缺少该系统名称；OWN-09/23 | VERIFY_PENDING | R11-A 仅补系统精确名称；复用既有 SYSTEM_ENTRY 边界 READ 投影，原徽标、未读账本、其他未分类保护及两次稳定确认不变；CI/设备复测后关闭 |

| R11-002 | 诊断/高 | 22:22–22:24 真机诊断 WARN=169、incidentCaptured=16、incidentRejected=153；64 条正常滚动误被固定 UNKNOWN 说明触发；正常窗口就绪、入口观察及未匹配导航也占槽。OWN-30，基线 a8dbf9f0e62f34db9819868db9fabc77b657d3c4 | VERIFY_PENDING | R11-B 精确识别正常 legacy 生产者记录，保留真实 WARN/ERROR/FATAL、显式声明级别及原始日志；原事故预算、节点证据及存储不改，新 CI/真机待验 |

D01-F 证据基线 04d704ef6137465f23c46768fe1fb5d4274e850a（R11-B；CI 46155874225 初查运行中，最近确认全绿为 R10-B 46153406059）。用户真机截图确认三按钮仍存在，用户授权只保留综合导出 ZIP。仅 MainActivity/LogRecordsDialog 退役两条独立入口及专属 picker/confirmation，保留综合导出确认、活动封存两种安全操作及底层事务；新增单入口和精确历史逆向回归。提交前 PP 前进 R11-A/B 两提交，保留其源码、测试、历史 pin 及治理证据，不覆盖。新 CI、真机待验；D01-013/014 独立候选不扩大，其他台账状态保留。

## 持续扫描范围

代码相似、语义职责、正反调用链、状态/缓存、监听器/回调生命周期、不可达及依赖/资源。当前现有架构检测与 G01-A 文档扫描继续使用；AI 发现的问题必须区分候选与确认。删除生产代码需独立任务授权及行为保护，不因本台账自动执行。

[职责归属表](RESPONSIBILITY_MAP.md) · [当前检查点](AUDIT_CHECKPOINT.md) · [R09-F 真机清单](FRDM-PP-R09-F-APK-DEVICE-REGRESSION.md) · [历史归档](../archive/README.md)。

R10-A 基线 aa68a9894146bab0d83a5cc6b7ff19ade398ed23 完整 CI 46151140749 success；F08/F09 真机修复效果仍待复测。R10-B 不因上一轮 CI 通过而关闭真机事项。

R10-003 追加 CI 证据：基线 0839659c0824bf77bc0c0136ca550090f0ae4f84，CI 46152556918 三项 PP reduction 测试同因失败（AppCompositionRoot PageRuntimeLifecycle 4 > 2），其他任务跳过；本次将持续未确认的观察结果归还现有 RunSessionCoordinator，组装层不重复判定，原阈值不变，新增回归断言。状态仍 VERIFY_PENDING，新 CI 及真机取证待验。

R10-003 取证复核：上传的 22:24:31 综合 ZIP 包含 incidents/page_nodes/page-1.json；对应运行目录 diagnostic_manifest.json 的相对路径、35138 字节及 SHA256 80340e9ab49778cd2e11638b75209751f7c752b186999e1ff8f51f79cd060d43 均与实际文件一致。此前误认为缺少清单项，现纠正；不修改清单格式。R10-B 完整 CI 46153406059 success；本次拦截及异常节点真机通过，容量等场景未穷尽。

R11-001/002 CI 修复：PP 17358ab84e595eb89467e69d6d1b5757ab326bf3（包含 D01-F）CI 46156120864 架构、Freedom APK、OCR APK success；单测和 CodeQL 失败。测试 fixture 对普通 ChatListCandidateSnapshot 调用不存在的 copy()，改为现有构造器参数，所有原断言保留；core 287 项中 1 项失败，启动样本预期 INFO 实际 WARN，改为固定启动前缀与独立路径字符校验，保留真实异常后缀负向断言并补充单独测试。未改变业务边界、日志取证预算或 D01-F UI。精确 pin/逆向，新 CI 待验；未穷尽启动旧正则在 CI 中未匹配的内部原因。

R11-002 第二次 CI 修复：1ece9c3cc23f5537260202655f751528cf340c93，CI 46157001787 core 288 项中 2 项失败（同一启动记录 INFO/WARN、直接 isRoutineLegacyObservation 断言），架构与两 APK job success，CodeQL 复核时未结束；旧 app fixture copy 编译错误未再出现。固定成功句和受限目录匹配从通用整行关键词筛选后移至筛选前，非法目录/后缀仍返回 false 走原分级。路径内关键词按元数据处理，实际异常后缀保护新增测试，旧断言不删。仅独立 Kotlin 启动匹配片段验证，不冒充完整 core/Gradle 测试；新 CI 待验。精确逆向恢复前一 blob 与历史 pin。

L09-B 补证（VERIFY_PENDING）：PP d40505ec658f1fd1f63ee18a181f61828b252c06 上述 03:33:36–38 入口点击拒绝及导航状态退役造成错误任务接管，关联现有入口、租约、手势及业务恢复职责。复用原导航 owner 增加入口定位/尝试事务和派发前复核，保护真实写入门禁及原双向边界搜索；新增基于故障时序的联合组件测试，非实际 Android 设备回放。新 CI 和真机待验，未唯一定位 Android 底层拒绝原因。

## L10-A 私聊已读边界与遍历耗尽

| ID | 分类/等级 | 证据与影响 | 状态 | 后续处置及关闭/复核依据 |
| --- | --- | --- | --- | --- |
| L10-001 | 私聊边界/高 | OWN-09；PP 17a443a049af28f3f0ac1056b1cf966d72fc99c8。044721-403 真机 seq879/886/888/892/902：仅一个列表视口、4 个 READ 私聊、末尾裁剪系统行，未经向下搜索直接确认已读边界和顶部，零人 TRAVERSAL_EXHAUSTED。实际集合行数/滚动方向未写入导出，不能据此证明下方确有未读。 | VERIFY_PENDING | 现有 executor 对已知非完整顶部增加下方证据准入；未观察未读时沿用原向下定位/物理边界复核，遇到明确未读继续原 READ suffix；旧空扫描在已知部分顶部须重证起点，原未完成记录保留。新 CI、真机多轮待验。 |

仅修改现有私聊遍历 owner。页面指纹、平台未读分类、手势及参数、操作权、检查点格式、招呼任务、配额和原交接门禁未改。历史 inverse 保留，新增六项组件回归。没有删除/放宽任何旧断言。后续独立任务：招呼卡片路由提前返回及私聊发送计数异常（本批不施工）。

L10-001 复核：PP 8684459c186310d154ee89900b3c0312f89e3238 完整 CI 46191671752 completed/success；标准、精简及配套 OCR APK 已上传。真机多视口复测仍待验，保留 VERIFY_PENDING。

## L10-B 收到招呼入口卡片导航恢复

| ID | 分类/等级 | 证据与影响 | 状态 | 后续处置及关闭/复核依据 |
| --- | --- | --- | --- | --- |
| L10-002 | 招呼导航/高 | OWN-04/05/07/08/10/23；PP 8684459c186310d154ee89900b3c0312f89e3238。044609-018 seq1121、1138、1146、1163/1164/1166：入口派发后列表宿主、卡片出现，非直接 CHAT_LIST→NON_CHAT 导致 PAGE_ROUTE_CHANGED，已有点击被 ROUTE_WAIT 阻断；044721-403 seq970/971 再现。手动退出后列表可接管。 | VERIFY_PENDING | 复用原入口导航阶段和限定期限；精确卡片控件/窗口证据仅作为同任务卡片过渡及已有招呼恢复的业务证据，原列表指纹不变。统一双快照、Android READY、租约、恢复确认及新鲜卡片复核通过后续接原导航，不重置列表账本。新增宿主→卡片→列表、暂缺证据、同卡片双样本及确认时变化的 runtime 回归；CI/真机待验。 |

仅修改 ChatPagePort 只读证据投影、现有 adapter 和 runtime 接线，原卡片目标策略、点击方法、阶段 owner、统一入口、页面指纹算法、UI 写入授权、手势参数、第一批私聊遍历及配额不变。既有 L09-B 历史逆向及全部断言保留。冷启动/进程重建且原入口导航阶段已丢失的卡片不作为本次授权恢复证据，保持原安全等待；不扩大到其他卡片或头像资料页。私聊计数异常另批处理。

L10-002 工程复核：PP 8f838c9a828ef38353167fb78b2e3da70c650a91 完整 CI 46231850118 completed/success，架构、全量单测、主/精简/配套 OCR APK 和 CodeQL 均通过。真机仍待验，保留 VERIFY_PENDING。

## L10-C 两人配额与跨任务循环保护

| ID | 分类/等级 | 证据与影响 | 状态 | 后续处置及关闭/复核依据 |
| --- | --- | --- | --- | --- |
| L10-003 | 配对任务/高 | OWN-09/10/12；PP 8f838c9a828ef38353167fb78b2e3da70c650a91。044609-018 seq251/955/1058：详情身份准入、发送确认、列表恢复完成，却无 PRIVATE COUNT；源码仅接纳未读来源行，明确排除 observedBusinessAdmitted。044721-403 seq520/815/817 招呼两次配额正常，seq847 private=null，seq902 私聊报告耗尽；单视口不证明全局无未读。 | VERIFY_PENDING | 真实 AI 确认发送且独立详情身份/当前租约/窗口/未完成访问证据通过时复用同一收据；原检查点落盘、列表验证、配额回调及唯一租约仍必须通过。私聊同一稳定联系人在同 slice 内不重复占用，发送收据全 run 去重；满额后成功接管才退休 slice，失败保留；异常交接/未决发送控制不得跳过配额或放行回调。新增四项组合/owner 测试，强化原详情发送回归。CI、真机待验。 |

无新增 owner、持久化字段、路由/指纹、手势、发送算法、未读边界、招呼卡片改动。招呼联系人去重沿用原 adapter 账本；私聊无平台 ID 的已准入行沿用当前稳定会话键（极端缺失仅原唯一收据），不以昵称跨会话推断真实身份。未完成的子事务、进程重启丢失的 run-local 配额不从旧持久化发送账本猜测；若需跨进程继续同一配额，需单独持久化契约授权。手动接管未满额保留已获得信用；已满且真实接管成功才退休旧私聊 slice，防止返回即重复交接。原 L10-A/B 真机待验不关闭。

L10-003 CI 接续：PP 722d4401a7f1d06b0497f9f6456b4e28404be27c 的 CI 46233519568 架构与资源门禁、独立 OCR APK 成功，business 1022 项中 1 项失败（r04cObservedVisitPersistsExactRequestBeforeSharedDraftAndConfirmation，行 4142，配额预期 1 实际 0）。新增模拟返回 snapshot 的短 Activity 与真实行 WindowRef 完整 Activity 不同、snapshot 代次 3 与行代次 1 不同，违反原 Android READY/当前窗口一致性门禁；仅将 fixture Activity/行代次与同一返回窗口对齐并补失败日志，原计数、收据、去重断言保留。精确逆向及 R01 登记，生产代码与其他断言不变；新 CI/真机待验。

L10-003 第二次 CI 接续：PP 66aa463c06f9a8f3c1f2b5716fdca9d58c07a41d CI 46234163628 架构、Freedom/OCR APK、CodeQL success；business 1022 项中 1 项失败，r04c 同一断言。日志明确显示 RECEIPT_RETAINED、INBOX_RECOVERY_VERIFIED、Android READY/双快照/UI操作权通过，随后原启动工作区 RECOVERY_REVERIFY、INBOX_ALREADY_VISIBLE，测试仅直接调用 runFullInspection，没有执行 AiReplyStartupReadinessCoordinator 所有的两次 300ms 新鲜稳定采样任务。修正测试驱动为实际执行既有 FakeScheduler 回调，新增恢复后仍 0/收据 ready、第二份稳定证据后仍 0、三份确认先于计数的断言；原计数及去重断言均保留，生产源码、门禁、参数不变。新 CI/真机待验；L10-003 VERIFY_PENDING。

L10-001/002/003 与消息拦截真机正向验收（2026-11-29）：PP 工程基线 61e8908b13c85ba21094568ba6033fb0084f292f，CI 46235033517 完整 success。用户确认两份正常运行：150454-430（私聊 2→招呼 2→私聊 2→再进入招呼列表；含一次视觉延期不计配额），150757-156（文本发送→消息拦截，拒绝/取消后自主恢复→开关 ON→原聊天→列表→1/2）。建立 [永久行为基线](DEVICE-ACCEPTED-BEHAVIOR-20261129.md)，按真实事件序号和测试映射固化，强化真实 runtime 多轮计数/转交轨迹，新增拦截 policy/操作权与拦截-only runtime/账本/返回配额组合测试；全部旧断言、生产源码、CI 及规则原文保留。原始 ZIP 不入库。设备 APK SHA 未记录，未覆盖实际 Android 完整重放或历史所有异常分支；保留各原问题 VERIFY_PENDING 的其余待验边界，不能以本次成功抹除历史限制。新测试 CI 待验。


## AI-First Runtime Observability — 新 D01-A 专项静态审计（2026-11-29）

与上方旧「节点导出/检查器 D01-A～F」同名但**不属于其重施工**。源码审计基线 PP `24fdac0ea63f5b4d1790c167cb1c1c62f91b60a4`，tree `a989f838a26506e2a4fe081618cfceb9317e7073`。完整链路、行号、事实/风险边界及 D01-B～E 迁移清单见 [AI 运行观测 D01-A 专项报告](FRDM-PP-AI-OBS-D01-A-ENTRY-AUDIT.md)。仅治理文档，不变动生产/测试/阈值；CI 与真机另核验。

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

旧 R09G-G03 代码相似组、D01-013/014 展示及旧缓存候选维持原状态；**本轮无新增可直接删除的生产旧代码证据**。现有 OWN 状态不变；本次未穷尽动态调用图或真机性能。

## BGP-02 冻结与施工文档复核（2026-11-29）

| ID | 类型 | 证据与影响 | 状态 | 后续动作 |
| --- | --- | --- | --- | --- |
| FRZ-001 | 冻结/高 | BGP-04 将全部已审计历史字节/逆向测试移出正常发现与阻断链，取消历史工作树门禁，保留业务、安全及架构检测 | VERIFY_PENDING | 核验本次 CI 与业务报告；实际设备验收不足单列，不恢复机械冻结 |
| FRZ-002 | 文档/中 | BGP-04 替换前序冻结解释，历史记录及原件完整性不设施工阻断 | VERIFY_PENDING | 核验现行施工入口及 CI |

复核基线 f7bed00179aef8091e6794c9d40ca65507cd6fc1；完整 Android CI 46255846854 五项成功，源码导出 CI 46255846859 成功。当前业务实现与安全门禁不改；未复测真机。尚无足以认定可直接删除旧生产代码的新证据。

BGP-03 基线 97e1c043961db60d8638ae3b1d4b677092cbedac（完整 CI 46259778074 success）；生产及 Kotlin 测试不变。当前 CI 新门禁和构建依赖待验，不宣称全部机械冻结退役。FRZ-002 维持待验。

BGP-04：PP 96f7c87b5aa6b963798a17339b20ca17fed1d0ef 上一轮 CI 46262272694 架构及 OCR 通过、单元测试失败（CI needs 逐字匹配），本轮按真实依赖集合更新该测试；账本实际类名为 ContactMessageLedgerTest。生产代码未改，本轮 CI 待验。

## AI 运行观测三批闭环验收 — 2026-11-29

| ID | 类型 | 当前证据 | 状态 | 边界 |
| --- | --- | --- | --- | --- |
| AIOBS-THREE-BATCH | 观测系统核心验收 | PP `fe8a580f3f2ef00bd73de915fc8ef15b84ac8894`；Freedom CI `46275570577` success；Source TXT `46275570550` success；156 项架构回归通过；最新 PP 真机 ZIP 的 v2 AI 导出协议、16 条 incident 索引、manifest 哈希和资源证据通过核验 | CLOSED | 仅关闭施工文档定义的 AI 运行观测与异常证据三批核心目标；其他业务专项、R09-F 独立设备清单和长期压力测试不随之关闭 |

## BGP-04 业务能力保护复审（2026-11-29）

用户确认：保护所有真机验收正常的业务能力、关键步骤、异常恢复及续接；允许在现有架构和安全边界内改变实现；以行为结果而非源码一致性判断退化，真实回归阻断交付。此记录不新增规则、冻结、审批或施工授权。

审计基线 PP `e8baa0d1421a0152d73061bb758ba1876f6d0b68`，完整 tree `532a453c47db48b416878a6d907c0658a43f14cb` 未截断。复核 AGENTS BGP-04、业务保护规范、R00/R01/R02/M04 历史测试及 CI、业务结果验证器。FRZ-001/002 复用原编号，主要历史精确比对已改 historical_，正常 unittest 不发现；M04 仍有退役手动入口的现行检查。全仓其余架构检查未逐项穷尽，不能宣称所有残余实现约束均已清除。主 APK 已依赖 arch-guard、test、build-ocr-plugin-apk、codeql。源码导出 46279145470 success；Freedom CI 46279145478 查询时 in_progress，FRZ-001/002 保持 VERIFY_PENDING，不恢复冻结。

| ID | 类型 | 证据与影响 | 状态 | 后续动作 |
| --- | --- | --- | --- | --- |
| BGP-AUD-001 | 业务覆盖/高 | business_capability_evidence.json 映射 13 类能力、11 组轨迹套件、18 项指定方法；verify_business_results.py 检查实际 XML 执行、失败、跳过及指定场景缺失。报告通过不证明生产全链路或真机行为覆盖充分。 | OPEN | 优先审计私聊/招呼、ID、发送、拦截、配额交替及恢复；按已验收证据核查实际生产链路与关键结果断言，验证真实退化能否被发现；只补实际缺口，不增加冻结。 |
| BGP-AUD-002 | 测试维护/中 | 验证器按测试类短名及指定方法名匹配，重命名需同步映射；属于结果证据关联而非源码冻结。 | LIMITATION | 允许等价或更强测试及映射同步维护，不另设审批、哈希或固定实现门禁。 |
| BGP-AUD-003 | 历史冗余/低 | R00/R01/R02/M04 四个历史测试文件共约 2317 行，含非发现历史方法及仍有效检查；尚未逐项证明可删。 | CANDIDATE | 如后续获授权，核对引用及现行安全/行为检查，区分历史代码与有效测试；不恢复历史冻结，不凭行数删除。 |

本轮未运行本地 Gradle、真机或全量故障注入，未逐项审计全部业务测试；不将 CI 成功等同于设备能力验收。原真机基线及其他专项状态不变。


## 招呼聊天首次绑定与导航续接（第一批，2026-11-29）

| ID | 类型 | 证据与影响 | 状态 | 后续动作 |
| --- | --- | --- | --- | --- |
| GREET-BIND-001 | 招呼活性/高 | OWN-05/07/10/23；PP `1bcc7795ebb8202799b1ff0e159e363f51c7046b`。真机 231347-653，seq2943、2946、2951–2954、2962、2977–2992：行点击及导航证据已确认，屏幕外节点正确延期绑定；区域刷新清空路径，后续路由比较失去屏幕外证明，等待耗尽后 PAGE_ROUTE_CHANGED。原判定至少自 660efd431521 存在。 | VERIFY_PENDING | 复用原只读导航来源保留逻辑，屏幕外详情不替代来源；首次绑定仅全量新鲜观察准入。保留原身份、窗口、租约、指纹、读写门禁及恢复期限；补真实 runtime/fake port 正负向组合回归，CI 与真机待验。 |

原始 ZIP SHA-256 `7a0ba0cae02dec11aa915a7c0bab552e5b592d6ac12c001883685531d8fb7e85`；安装 APK Git SHA 未确认，原 ZIP 不入库。正常证据沿用 DEVICE-ACCEPTED-BEHAVIOR-20261129.md A 与本包第一位招呼完成 seq2853。新增测试：`AiReplyObservationRuntimeTest.unboundGreetingRegionRefreshKeepsNavigationSourceUntilFreshBinding`、`unboundGreetingRegionRefreshCannotAdmitDifferentChat`，纳入现行结果证据映射，保留既有首次绑定、绑定后刷新、不同窗口拒绝、回调等待、期限耗尽等全部断言。组件回放非 Android 真机端到端；本地 checkout/Gradle 不可用，未执行修复前失败/修复后通过的实测，不预报 CI 结果。旧私人任务恢复标识与取证预算问题另列第二、三批，不在本批改动。无新职责 owner，不变更职责表。


## 跨任务恢复上下文隔离（第二批，2026-11-29）

| ID | 类型 | 证据与影响 | 状态 | 后续动作 |
| --- | --- | --- | --- | --- |
| REC-ISOLATION-001 | 恢复身份/高 | OWN-04/05/07/08/09/10；PP `d137be6efa663f3a8a129d865349a608628d55fd`；231347-653 原始 ZIP SHA-256 7a0ba0cae02dec11aa915a7c0bab552e5b592d6ac12c001883685531d8fb7e85。seq743–744 私聊恢复已完成；1752–1754 新检查点 UnknownPage/VerificationStarted accepted=true 但 ACTIVE→ACTIVE；1777–1784 同；2291/2307/2953 招呼重试沿用旧私聊身份；2988–2990 新招呼恢复仍 ACTIVE→ACTIVE。Dispatcher 与 reducer 在 ResumeCompleted 后未同步退役本地身份，后续 reducer 拒绝新 checkpoint 而 manager 仍记录 accepted。 | VERIFY_PENDING | 仅真实 RESUMING→ACTIVE 成功后同步 reset 本地 reducer/dispatcher；无 active identity 的显式旧生产回调拒绝；普通业务重试按 task/run/context 匹配派发，旧私聊列表回调按原 run/action generation 隔离。保留挂起 private manager lane、持久游标和原操作权门禁。 |

三项新增回归：UnifiedRecoveryTransactionManagerTest.completedRecoveryRetiresBothIdentitiesBeforeNextPrivateAndGreetingRecovery、suspendedPrivateLaneSurvivesGreetingRecoveryAndRejectsLatePrivateCallbacks；AiReplyObservationRuntimeTest.greetingObservationRetryDoesNotAdvanceSuspendedPrivateRecovery。现有业务证据映射加入这三项，不删减历史用例。原始 APK SHA 未核验；组件与 fake port 非 Android 真机重放；未运行本地 Gradle，CI 及设备待验。第一批原 CI 46280912903 cancelled，包含第一批的施工基线 Freedom CI 46286011693 五个 job success；GREET-BIND-001 仍待设备验证。未改观测预算、诊断分类和导出；第三批另行处理。无新 owner、无已证明可删旧代码。

REC-ISOLATION-001 CI 接续：PP `aa004ab557a3818fac875fb8639a71ea4307cdda`，Freedom CI 46286911275 失败于架构测试 job 141421522726，160 项中 1 项失败；P6 检查要求 accepted 后赋值 activeIdentity 的原表达式，第二批新增完成清理时改为嵌套条件，造成静态检测不匹配。保留原 accepted 身份写入，随后仅在已接受且 RESUMING→ACTIVE 的 ResumeCompleted 时 reset，两分支最终状态与第二批等价；全部检测、安全断言、测试与 CI 不改，单元测试及 APK 在上一轮未执行。本轮 CI 与设备待验。


## 异常取证与恢复结果闭环（第三批，2026-11-29）

| ID | 类型 | 证据与影响 | 状态 | 后续动作 |
| --- | --- | --- | --- | --- |
| OBS-CLOSURE-001 | 观测/高 | OWN-30/31/08；PP `8127168f0512c7b8710d1ca06e881aa3cfd552ee`；231347-653 原 ZIP SHA-256 7a0ba0cae02dec11aa915a7c0bab552e5b592d6ac12c001883685531d8fb7e85：2989 主事件无丢失，111 WARN、16 captured、95 rejected、12 postLimited、1 resolved、15 unresolved。seq34–186 用尽 16 WARN 名额，15 条无精确事务键；seq709 真实 recovery OPENED 未独立取证。seq34/2527/2735/2824/2946 的正常生产者文本误分类。 | VERIFY_PENDING | 精确正常文本归 INFO，不影响显式生产者 WARN 或真实失败；无事务键 WARN 最多12/16、后置窗口最多3/4，保留总32、WARN16、非FATAL28及原字节和窗口时限。拒绝计数仍如实保留。 |
| OBS-CLOSURE-002 | 导出关联/中 | incident-123 latest_evidence seq148 为精确终态；单 incident 导出原来只从 timeline 收集序号，窗口后终态可能遗漏。原导出使用 occurrences 而非 consecutiveFailures 分类；未关联的 15 条不是业务恢复失败证明。 | VERIFY_PENDING | 复用 transactionKey/outcome 验证终态身份、序号、状态；导出明确证据路径/序号/状态，选定 incident 引入可证终态引用且仍遵循时间/任务筛选；分类用连续失败数，资源指标显式报告原有缺口。缺失或错代次不推定恢复，旧存储状态原样展示。 |

新增三项回归及现有结果映射。未改变业务任务、手势、页面指纹、恢复 reducer、统一入口、ZIP 打包接口或协议版本；无新增 owner。无本地 Gradle 或完整 checkout，真机回归待验。分配保留只保护显式键免受无键 WARN 竞争，不能保证无限或任意多的已关联 WARN 全部取证；原始日志继续有界留存，不把所有 WARN 或预算拒绝当成业务失败。其他误分类候选（未读审计聚合字段、结构探针、legacy recovery 重复记录）仍待精确生产者证据审计，不进行宽泛降级或猜测合并。

OBS-CLOSURE-001/002 CI 接续：PP `9b70cd711f53eebf02a40f4f0cfe8a8e15c58110`，Freedom CI 46288373019 job 141426688791，core 307 项中 1 项失败（正常 CHAT_DETAIL_VERIFIED 仍为 WARN），app 1010 项中 1 项失败（Only a sealed run can be selectively indexed）。精确正常里程碑匹配移至通用关键词判断前，保持完整匹配、真实异常后缀及显式 producer WARN 原断言；具体分类运行分支未本地复现。新增晚到终态测试补原有 diagnostic_manifest.json 封存 fixture，不修改生产封存门禁、期望值或删减断言。架构、Freedom APK、OCR APK 及源码导出已通过，上一轮单测失败；本轮完整 CI 待验。


## FULL-01/02/04/06：正向消息与读取准入闭环（2026-11-29）

| 编号 | 类型 | 证据及修改 | 状态 | 待验 |
| --- | --- | --- | --- | --- |
| FULL-01 | 消息归属/高 | 013447-496 ZIP SHA-256 bfb173df9215e22c001904904a744bd3bf911e3d40d8026dd95e6e66dccef465，page_018.txt 与 00003_chat_screen.png（不入仓）：Row 3 完整可见的 message_root/头像/正式消息内容外壳中只有独立 mgs_show_web/WebView 展示宿主及 cover/default 展示结构，无正式正文/媒体；Row 4 通用辅助行。用户确认两条正文。限定完整可见、完整层级、唯一展示分支、无竞争正文/媒体/候选及未知兄弟 payload，复用既有 NON_MESSAGE 归属；不是卡片类型、文字、WebView 通配过滤；其它未知结构保留。原逐行运行分类未记录。 | VERIFY_PENDING | 实际分类器、OCR 分类合并与有效序列组合测试；设备复测 |
| FULL-02 | 活性/高 | 同包 seq838–1203 五次 OCR 2/2 成功但末行未确认；共享 ChatMessageBatch 提取原 suffix 证明供 OCR 前结构阶段复用，未解决时走现有只读回退，禁止因缺失结构重复 OCR；OCR 重取发现新未知尾部亦重走原结构观察。保持发送确认路径、视觉延期和所有下游安全条件。 | VERIFY_PENDING | 私聊/招呼 runtime 组合测试 |
| FULL-04 | 诊断/中 | 原 6134–6169 拒绝早退导致 6401–6407 结构摘要无法输出；拒绝时新增有界只读行索引/枚举/有效末行诊断，复用原 onLog，不扫描节点、不记录正文/身份。 | VERIFY_PENDING | 检查导出及日志容量 |
| FULL-06 | 活性/高 | 原 6324–6332 普通列表私聊 callback=false 后无显式重检；招呼同类。仅已准入但没有草稿占用/成功终态走原有低频重检，不把未启动当成功；private recovery attempt 在草稿实际占用时复位。 | VERIFY_PENDING | 普通私聊 callback 首次拒绝后再次准入组合测试；招呼待真机 |

基线 PP `1522f74d020efd08296bbae9758d9991fc22c9c9`，Freedom CI 46289072893 五 job success。FULL-03/05/07/08 及整条真实业务组合 FULL-09 保留待后续阶段；没有证明可删的旧代码。原始 Android 节点/原生插件与模型服务未执行；组合测试使用脱敏结构及 fake port，不能宣称真机等价。保持原架构、原门禁、手势、页面指纹、发送、配额、持久化、CI 不变。


## FULL-03/05/07：OCR恢复续接、用户停止与异步代次隔离（2026-11-29）

| 编号 | 分类 | 源码证据与本轮修复 | 状态 | 验证与遗留 |
| --- | --- | --- | --- | --- |
| FULL-03 | OCR恢复/高 | `MomoChatMessageOcrProcessor` 的 60s 批次超时原先在唯一完成 CAS 前执行 `OcrManager.markTimedOut`，存在已完成批次的迟到超时误伤较新 Binder 连接风险。仅让胜出的超时批次隔离连接；原工作线程实际退出前保留独占批次租约。`ChatMessageReadCoordinator` 原 65s watchdog、OCR 结果代次拒绝、原会话新快照重检保留，并加入超时后新鲜结构读取及旧结果拒绝回归。 | VERIFY_PENDING | JVM/CI 组合验证待核；真实 OCR 插件 Binder 超时与恢复必须真机复核，不得推断已恢复成功。 |
| FULL-05 | 停止终态/高 | `RunSessionCoordinator` 已在清理旧业务运行时前推进运行代次；`AppCompositionRoot.onUserRunEnded` 原仅清理恢复调度与检查点，进程 `UnifiedRecoveryTransactionManager` 可能仍保留旧代次未决事务。增加显式用户运行结束通知，对现有全部未决 lane 记录 `RECOVERY_TRANSACTION_INTERRUPTED` / `STOPPED_BY_USER` 并退休；不记录虚假的 `RESOLVED`，不用于普通 Service 重连或跨任务交接。 | VERIFY_PENDING | 增加跨代次未决事务被用户停止收尾的回归；真实停止/归档关联待真机复核。 |
| FULL-07 | 回调隔离/高 | `AiReplyObservationRuntime` 的部分重试任务曾在检查旧代次/旧 visit 之前清空共享句柄。现有单一 sessionTransition 句柄通过调度令牌与现有 run/action 代次隔离；消息读取、草稿、模型恢复、准备重试先校验代次再清句柄，取消时推进代次，原定时参数与原租约/指纹/发送保护不变。 | VERIFY_PENDING | 需核实 CI 现有全量 Kotlin 回归与真机跨任务切换；不宣称已穷尽全部异步回调。 |

保留 FULL-08（发送成功证据边界）与 FULL-09（生产完整链路组合回归）为后续独立任务。本轮不改手势算法、UI 写授权、安全断言、页面指纹、重试间隔、配额或持久数据契约；不删除测试及文件。观测系统复用现有诊断事件与日志入口，不新增 owner、导出接口或采集预算。尚无证据证明可删除旧代码。


## FULL-10：合法模型终态完整交接（2026-11-29）

| ID | 当前实现/源码根因 | 本次修复 | 状态/验证 |
| --- | --- | --- | --- |
| FULL-10 | PP 审计基线 `ab9bbecd15b6c25c77a41c4646534e7bfffe8aa3`；`AiReplyDraftCoordinator.finish()` 对 `MODEL_BUSINESS_WAIT/DO_NOT_REPLY` 清除草稿等待，但仅对 PRIVATE 记录 visit/window 成功终态；招呼缺少同等合法无发送事实与异步通知。 | 保持唯一状态 owner；对私聊及招呼记录原 visit/window 的合法无发送终态，并通过包含 task/request/visit/window/lease/reason 的不可变事件通知现有 Runtime。Runtime 仅对当前任务和会话校验后请求原有只读页面观察；不执行 BACK、发送或配额动作。结构化日志不包含原始消息/用户 ID/会话键。复用原 VisibleDraftFlowTest 验证两业务 WAIT/DO_NOT_REPLY 与技术失败隔离。 | VERIFY_PENDING：CI/业务实际续接及真机待核；原 FULL-12（招呼从终态安全返回的消费者处理）独立保留，不因本次事件补齐宣称已修复停滞。 |

无新增状态机/协调器/观察系统；未改手势、提示词、OCR、页面指纹、发送安全断言、恢复参数、任务配额、原文档规范及现有测试门禁。无已证实可删旧代码。

## FULL-12：收到招呼合法无发送终态消费者闭环（2026-11-29）

| ID | 当前根因 | 本次修复 | 状态/验证 |
| --- | --- | --- | --- |
| FULL-12 | FULL-10 已将 `WAIT/DO_NOT_REPLY` 终态交给 Runtime，但收到招呼消息读取分支仍把空草稿视为未完成，未进入现有安全详情返回与列表双快照消费链。 | 复用现有详情页安全 BACK、列表双快照和唯一收到招呼任务租约；新增合法无发送返回事实。列表确认后推进当前行并清理临时绑定，不写发送收据、不生成配额凭证、不消耗 2 人配额。 | VERIFY_PENDING：本地 Gradle/CI、收到招呼组件回归及真机交替运行待验证；未验证前不宣称 CLOSED。 |

## AI incident 页面截图覆盖修复 — 2026-11-30

| ID | 类型 | 当前证据 | 状态 | 边界 |
| --- | --- | --- | --- | --- |
| AIOBS-SCREENSHOT-COVERAGE | 观测缺口修复 | 原故障 ZIP 的 incident 目录仅有事件/节点树，manifest 明确 `screenshots: not_captured`；PP 当前施工加入 incident 统一截图触发、`screenshot.png`/状态文件、AI 导出引用及 3 项新增架构回归；166 项本地架构回归通过 | VERIFY_PENDING | Android 编译、CI 和真机故障包仍需确认截图实际落盘；不改变业务运行逻辑、手势、页面指纹、安全断言或导出入口 |

本次未修改手势算法、页面指纹、发送安全断言、模型决策、配额计数规则或原有失败延期路径；无新增文件、无删除文件。未发现与 FULL-12 直接相关且已有证据证明可删除的冗余或旧代码。

## R12-001：收到的招呼返回后私聊租约恢复被过渡门闩阻断（2026-11-30）

| ID | 分类/等级 | 证据与根因 | 修复与状态 | 边界/待验 |
| --- | --- | --- | --- | --- |
| R12-001 | 双任务交接/高 | 用户上传运行包的 canonical `events.jsonl`（seq 1094–1098）：招呼任务保留租约时，普通消息列表双快照验证成功（`INBOX_CONFIRMED`），随后私聊租约恢复记录 `OWNERSHIP_REJECTED` 并循环重试，直至用户主动停止。生产链 `AiReplyObservationRuntime` 已验证返回事务后调用 `claimTaskOwnership(PRIVATE_MESSAGES_TASK_ID)`，但 `receivedGreetingsOwnershipRecheckPending` 仍作为私聊 claim 前置否决；该特定已验证返回路径未解除过渡门闩。 | 仅在招呼返回事实和普通消息列表双快照均确认后，先解除该过渡门闩，再通过原私聊任务租约转交与 `RunSessionCoordinator` 页面准入；增加无敏感用户信息的仲裁日志。将门闩阻断→已验证交接可申请并取得唯一租约的断言并入现有私聊黄金闭环支撑阶段。状态：VERIFY_PENDING。 | 保留 Android READY、独立双快照、适配器返回事实、唯一 UI 租约、页面准入、原私聊遍历游标及配额；不放宽未验证页面、手势、写授权或安全断言。已加入本地测试，完整 Gradle/CI 与真机交替运行待核验。 |

诊断补正：该故障包包含 canonical 诊断事件日志及 incident 证据；`runtimeLogCount=0` 是样本级镜像计数，不能据此判定全局运行日志缺失。本次修复针对运行链路中的交接活性缺口，不改日志导出协议或 incident 截图机制。施工基线 PP `97197b2cf6f6a009841e5e2aca926796b56b8a80`。

## 第五步：CI 入口按四组整理与验收

| 基线 | 施工范围 | 推送前验证/状态 | 保护边界 |
| --- | --- | --- | --- |
| PP `f397c76b42d4fed2c2df67e063d7ae87260cd873` | 主工作流 `android-build.yml` 显示四组责任；所有 Gradle module tests 合并为一次 `--continue` 调用；Gesture Core 三个既有 Gradle include 的测试文件补入六个算法行为用例；新报告门禁要求六个指定用例实际执行、通过且未跳过；R09-F workflow 检查覆盖分组、测试入口和最终发布依赖 | Python 架构套件 168 项、边界扫描、XML/YAML 解析与 diff 检查通过。推送前 CI：PENDING；真机：NOT_RUN。最终 CI 状态应在交付记录中按实际 run 读取，不由此处预写 PASS。 | 未改手势生产实现、算法参数、写授权、无障碍入口、安全断言或页面指纹。候选 APK 仍可并行构建；最终 verified APK 仍等待完整 Gradle tests、两 APK builds 与 CodeQL。缺失/空白/跳过/失败的 Gesture Core 必需行为报告均阻断发布。 |

备注：治理检查点 `AUDIT_CHECKPOINT.md` 当前含 NUL 字节且不是有效 UTF-8，本步骤不覆盖该未知二进制内容；本次阶段记录放在可读审计台账及交付简报中。CI 成功也不能替代真机验收。


## AIOBS-013：私聊首会话消息读取与 OCR 证据链（2026-12-01）

| ID | 根因证据 | 修复 | 状态与边界 |
| --- | --- | --- | --- |
| AIOBS-013 | 故障运行中未形成消息批次/模型输入事件；同一页面的节点树含标准消息列表及消息行结构，但缺少“结构读取是否调用、正式正文候选数、OCR 是否触发、回调是否过期、运行时为何无模型输入”的持久化诊断事件，无法确认零消息发生在哪一阶段。旧 incident 截图回调失败也未保留调度提交失败的具体原因。 | 沿现有 MomoSocialAdapter、AiReplyObservationRuntime 与 RunDiagnosticsPort 记录结构读取、OCR 回调及消息批次结果；仅保存状态、计数、窗口/代次和原因，不记录正文；继续执行原窗口/任务租约复核和过期结果拒绝。Android 截图协调器在主线程 post、超时 runnable 或回调 executor 无法提交时完成失败回调并释放截图可见性租约，避免等待方永久悬挂。 | VERIFY_PENDING：本提交后的 Android 编译、CI 与真机故障复验待运行。此改动补齐归因证据与截图回调失败闭环，只在唯一 message_root/正式行锚点、完整可见层级、可靠列表坐标、唯一叶级 TextView 和明确方向同时成立时补充 OCR 目标；OCR 结果仍须通过原批次与页面/任务租约复核后才能进入模型，不将节点文本单独提升为正文，也不放宽安全门禁。 |

## 底层保护规范符合性整改（第五阶段第一批，2026-12-01）

基线 `7ccccc0e5030e842c2043cdaea8718050a9563eb`，原 CI 46720596407 success。以下是上一轮 BP 编号与已有事项的对应记录，未完成或未验证不得关闭。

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

## OCR-REG-001：覆盖更新后绑定拒绝与独立推理超时（第五阶段 OCR 专项）

- PP 审计基线 `05011b5e90b43fae770dc5f0791d6fd55d5ebfaf`；11 月 29 日末源码对照 `47d2bccbbfc2848bf958d342c25bba57aa6ff58a`，用户确认 11 月 30 日之前运行正常，具体设备 APK SHA 未取得。11 月 27 日五秒期限已存在；11 月 30 日后 `616ff8f` 增加批次预检，`caedf90` 有界传输与信任保护，`faf18bd` 新增默认 service-only 激活门禁及期限/连接隔离，`2baab3b` 恢复显式前台 OCR 激活。不得以源码时点代替实际设备安装身份。
- 最新原始 ZIP SHA-256 `5eca8bf53350353b32c3559c78cd8c4dde1a55fab2884ee3cb5c085afa4058dc`：seq791–803 首次两次 bindService false、seq795 WAKE_SKIPPED_SERVICE_ONLY；6 批、12 次绑定拒绝，无推理；用户主动停止。较早 ZIP `49619ac994dc1959b8164691b2fc903ab1290d1df1d98612cd3110b61b8ed8c7` 存在真实成功 Binder 调用。独立测试截图 720x1600，SERVICE_READY 后 Binder 调用 5718ms，FREEDOM_OCR_INFERENCE_TIMEOUT；不证明 Native 死锁、不证明两次故障同因。
- 源码退化：启动及业务 preflight 默认禁用原激活路径；独立 OCR 无运行 ID 时未开已有插件诊断管道。复用 MainActivity 原有预检及运行启动等待入口：显式用户启动可授权同一在途预检进行前台插件激活，取消/离开/等待结束撤销；最多等待 8s OCR 预检（不作为非 OCR 业务成功门禁），运行中仍 service-only，不修改签名、传输、期限、恢复/操作权、手势、指纹及持久化。NoDisplay 激活如触发 Activity pause，原 UI 取消语义仍生效。独立测试复用同一有界管道及解码器显示阶段诊断；绑定诊断增加 stopped、versionCode、lastUpdateTime。未修改插件引擎，推理耗时根因待完整阶段证据。
- OcrProtectionTest 增加显式许可/撤销代次和独立诊断终止帧保护。旧 CI 与真机成功不替代本次验证，状态 VERIFY_PENDING；完整 CI、同设备覆盖更新后独立测试及两轮业务验证待执行。原始 ZIP、截图、消息正文不入仓。

## 第五阶段公共缺陷集中修复：2026-12-03 真机事故（REC-ISOLATION-001 / PROCESS-EXIT-EVIDENCE）

- PP 基线 `8a671581a005f3207db95679fe2d087d50965912`。原始 ZIP SHA-256（用户侧保留，原始消息、截图、节点树不入库）：独立 OCR `fbd792c089957aebc27bb200498de5dc8540d8ab88102a4d3d5eea357494f52e`，真机运行 `3d840c98440e9f9c05948ccb32b620f05c21850a01aa2c1b225eaa8546918743`。独立 OCR ocr-32/35 分别成功 25/44 行，Binder 3323/3971ms；真机保留 20 次 Binder 成功、无 bindService false，seq5962 OCR 批次成功。导出握手 hostVersionCode=1375/pluginVersionCode=1378，未证实对应当前源码 SHA。
- seq4108–4150（04:26:54–57）正常招呼返回已获私聊操作权却触发 PRIVATE_RESUME_AFTER_GREETINGS/UnknownPage；复现旧日志正常续接误入异常恢复。现有配对唤醒统一处理正常返回及待机游标续接；保留两次新鲜快照、Android READY、租约、未决写入/草稿及独立视口重定位。真正不确认页面仍走原异常恢复，未放宽指纹/安全检查。新增现有私聊黄金测试内的正向续接及无异常恢复验证。
- seq6224–6715（04:28:23–57）：入口搜索期间两次 UNKNOWN_WRITE_HOLD（6420/6530），ENTRY_WRITE_AUTHORIZATION_NOT_READY 后退避，后续进入卡片。不可用时禁止写入是正确的安全保护；路由证据短暂不完整的根因未确定，不删门禁。seq6788 再次 REANCHOR，尚缺新旧视口比较证据。seq1586 私聊资料页暂态失败后 seq1697/1707 已续接，未证明失败缓存仍阻断。旧日志点击来源缺失导致未生成草稿，当前已有 Inconclusive 及安全隔离回退，需最新版本真机复核，不重做旧修复。
- seq6813 头像手势完成、6830 资料页导航关联，6848 Dialog 窗口，6857（04:29:08.453）最后原进程记录；6858 下次启动恢复，报告 ABORTED_UNCLEANLY；04:29:54 无障碍授权已关闭。17 次取证/190 次拒绝；无致命异常堆栈。不能确定 Java/Native 崩溃、ANR 或系统回收。现有 RunDiagnosticsManager 的活动标记追加真实 PID/进程名，恢复时在 Android 30+ 有界查询同 PID、同进程名、同运行时间范围的系统退出记录，唯一匹配才附原因码/状态/时间/资源数据，不导出平台原始堆栈或 description；旧标记/无记录/歧义显式缺失。保留原 ABORTED_UNCLEANLY 语义、原导出入口及报告，未声称修复进程退出根因。
- 本批为第五阶段已确认正常续接缺陷的生产修复及进程退出观测补强；OCR 推理超时、入口观察截断、招呼视口重新定位和故障取证优先级仍为 VERIFY_PENDING。完整 CI 和真机复测待验收，不能据此关闭第五阶段或声称同类缺陷已全部消除。

## 第五阶段 5B — 正常重新进入后的重复回顶（REC-ISOLATION-001）

- PP 基线 `0ba66ace8b835d4a88c714e84bc78fcf5d0e87c4`，5A Freedom CI [46967694767](https://github.com/ttiaogou/FRDM/actions/runs/46967694767) success。既有真机故障记录见本台账前项：22:24:10 REANCHOR、22:24:25 TOP_REANCHORED；04:29 前 seq6788 再次 REANCHOR。原、新视口行身份比较没有完整保留，不能证明每次回顶均不必要。
- 源码确定性缺陷：MomoSayHiTraversalState 正常保留检查点的交接与异常恢复原先仅使用完全相同的有序视口判定。已完成前缀行离开视口、后续连续锚点不变也会触发反向扫描。现有遍历所有者将原重入 pending 改为唯一重入分类（NONE/VERIFIED_HANDOFF/RECOVERY），只有已验证普通列表返回、preserveTraversal=true 且检查点保存成功授予本次内存许可；restore 撤销许可。原页指纹、完整树、READY、租约和候选准入不变。仅前向正常续接且至少两条旧唯一有序锚点形成连续后缀、所有缺失前缀已处理且非延期，才继续当前新鲜列表；缺后缀、内部断裂、乱序、重复、单锚点、真实重连及耗尽后新扫描保留旧安全回顶。已有反向任务不被取消。保持原行哈希、持久化结构及手势参数，新增日志 VERIFIED_HANDOFF_CONTINUE，不输出用户身份内容。
- 同类审计：私聊已有 hasRestoredViewportContinuity/reanchorRestoredMessageList、独立边界证据，5A 正常续接已接入；浏览走原 AccountBrowseRuntime / DynamicPageRecovery 和独立 feed return，不存在本次完全相同的招呼回顶条件；不统一不同遍历策略、不顺手改动。行哈希含时间/距离等可能变化字段，未授权改身份键；若实际视口没有足够连续锚点仍应回顶。入口搜索及目标头像可见性滑动属于不同事务，本批不改。
- G-GREETINGS 适配层现有 MomoIdentityProfileRecoveryTest 中追加生产遍历状态回归：正常移出已处理前缀续接、保留延期、未读新行不标记完成、恢复权限非持久化、错误/不完整证据回顶、反向/耗尽/重连保持原保护、保存失败保留重试；不新增测试文件、不改既有断言。自动化 PENDING，设备 NOT_RUN；需以最新安装版本多轮交接证据验证实际回顶减少，不宣称原真机每次回顶根因均已确定。

## 第七阶段 C 批证据核销（关联原编号）

- 基线 PP `c8adccede769e60194b3a94ac8858d60409d23f7`；A [CI #1399](https://github.com/ttiaogou/FRDM/actions/runs/47028929759) 与 B [CI #1401](https://github.com/ttiaogou/FRDM/actions/runs/47030437942) success。完整实际证据、固定 SHA 补取清单见 [AUDIT_CHECKPOINT](AUDIT_CHECKPOINT.md)。本节不新设施工规则、不关闭其他原有待验问题。

| 任务书编号 / 原台账关联 | 实际证据和处置 | 状态 |
| --- | --- | --- |
| 7-01/02/09 / R09G-G06 | A 批动作事实、同一请求一次结算、招呼行来源关联；浏览/招呼黄金入口及现有身份组件回归。A/B CI 均成功；Android 实际派发与跨窗口现场仍待独立设备验收。 | VERIFY_PENDING（工程回归通过，D/真机待验） |
| 7-03/10/12 / R09G-G04/G06 | B 批内部 Boolean BACK、孤立旧草稿发送链移除；延迟招呼快照经原统一只读观察并绑定请求/原租约。B CI 成功，D 最终全仓引用复查尚待执行。 | VERIFY_PENDING |
| 7-04/05/06/11/13 / R09G-G01/G03/G04、GOV-001 | 原图片/拦截子事务和不同 lane 保留；旧 SPI 的 fixture/default 与实际完整生产接线区别，词法相同 6 组及单引用 UI 候选按 B 检查点处置。没有新增可直接删除文件的证明。 | RETAINED / 候选单列 |
| 7-07 / DOC-007、GOV-001 | 当前 #1401 的 11 个 G01A 失效链接已逐项映射现行实际执行证据或固定历史 commit；OWN-11/13/18–23/30/31 更新，原 A/B/C 建档等级保持；C 新 CI 与链接回读待验。 | VERIFY_PENDING（链接修复）；GOV-001 原状态保留 |
| 7-08 / DOC-007 | #266 四 TXT 只含 240/434 Kotlin；194 项固定 SHA 原路径/blob 补取索引已写检查点。工程导出 workflow 独立授权未给出，不变更；全量导出缺口尚在。 | OPEN |
| 7-14 / BGP-AUD-001/002、R09G-G09 | 实际 XML 13 套件/76 项全通过（含插件 6）；三条黄金入口及 13 组不变；新增 5 个已执行的支撑 suite 至原能力映射（覆盖 ownership/ocr/media/recovery/storage/diagnostics），C CI 待验。无证据证明图片池资源生命周期、实际联系人账本 DataStore、完整原组合导出与清理保护、配置 UI/节点资源寿命/平台拦截均等效；登记独立缺口，不删历史契约、不把组件或 CodeQL skipped 冒充设备/扫描通过。 | VERIFY_PENDING；BGP-AUD-001 OPEN，真机 NOT_RUN |

5F OCR 连接/推理异常、5G 非正常退出、5H 故障现场优先取证继续作为后续专项，本次没有修改其运行逻辑。

## 第七阶段 D 批复查与回归补证（沿用原问题编号）

基线 PP `a07197aed9f9c3942393536f4608c93b90dd63fa`；完整 tree、指定引用检索和 #1404 实际 CI/XML 证据见 [AUDIT_CHECKPOINT](AUDIT_CHECKPOINT.md)。本轮修改仅恢复原保护与记录证据；新提交 CI 未执行完毕前不得将用例或 D 批标记通过。

| 编号 | 本次证据和处置 | 状态 |
| --- | --- | --- |
| 7-01/02/09 / R09G-G06 | A 实际改动和当前主链复核，基线三条黄金通过；真实 Android 派发/点击来源竞态待设备确认。 | VERIFY_PENDING |
| 7-03/10/12 | 434 生产 Kotlin 及 14 Kotlin 测试指定旧符号零命中；B 原内部旧入口/Handler 已退出，当前统一事实/观察接线保留。无静态引用不等于动态形式化证明。 | 工程引用复查通过；真机 VERIFY_PENDING |
| 7-04/05/06/11/13 | 现有合法业务子事务、检查点 lane、兼容端口、资源所有者及 advisory 候选按 B 理由保留；共享 manager/READY 接线复核。 | RETAINED / 平台边界待验 |
| 7-07 / DOC-007 | C #1404 架构门禁通过，当前日志无失效候选；历史路径与当前映射区分。 | 现行链接修复工程验证通过；GOV-001 不关闭 |
| 7-08 | 240/434 工程导出、194 固定 blob 补取核验；未获独立 workflow 修改授权。 | OPEN |
| 7-14 / OWN-21/31 / BGP-AUD-001 | 恢复原组合导出/清理、拦截 policy+授权完整轨迹、联系人业务账本失败持久化断言至既有测试文件；保留历史断言，新增损坏回读拒清理。Android 实际 SharedPreferences/MediaStore/节点/配置 UI/SAF/拦截控制链仍未验，不将测试端口当平台。 | VERIFY_PENDING，新提交 CI 待验；BGP-AUD-001 OPEN |
| D3/D4/D5 | #1404 基线 CI/XML 通过；本批回归新增，需核对实际报告，CodeQL 依策略 skipped；无最新真机。 | 新 CI PENDING；设备 NOT_RUN；5F/5G/5H DEFERRED |

## 第七阶段 7-08 专项验收（2026-12-02）

- 用户独立授权仅修改 PP 的 `.github/workflows/export-pp-source-txt.yml`，另明确要求验收后更新本审计台账；施工基线 `0f2e30f90bfe30b5fef95b47d2bcd2ec27bb27dd`，修复及验收 SHA `3ba81c80730a7257db9dc00a5ff8e530db71b9bf`。修复提交仅变更该 workflow，生产代码、其他 CI、测试及 APP 运行日志导出均未修改。
- 根因：原分类无法匹配时返回 None，源码直接遗漏；最低数量检查无法阻止缺失。原覆盖 240/434 Kotlin（55.3%）。修复：Git HEAD 与 index 生产源码集合一致性核对；原四类分类保留，未匹配归系统运行；完整相对路径、原始字节、每段 SHA-256 和长度、提交 SHA；逐段回读并与对应 HEAD Git blob 比较，严格拒绝遗漏、重复、额外数据及内容差异。生产源码定义为 Git 跟踪的 src/main 下 Kotlin/Java/AIDL 及常见 C/C++ 源码与头文件；本基线实际 434 Kotlin + 6 AIDL = 440，资源、测试和构建配置不纳入本指标。
- 实际 [PP Source TXT Export #269](https://github.com/ttiaogou/FRDM/actions/runs/47035622834) success；日志 `files=440 expected=440 missing=0 duplicate=0 content_mismatch=0 coverage=100%`。四 TXT 分别 117/259/42/22 段。
- 下载 [实际 artifact 15685552682](https://github.com/ttiaogou/FRDM/actions/runs/47035622834/artifacts/15685552682)，ZIP SHA-256 `14803d4ac76c6eacfa727566502a8b7513e4b087c5e1ac132d90776bbfea7692`，独立复验四个 TXT、统一提交头、440 个完整路径、原始字节长度、每段 SHA-256、UTF-8 与终止边界全部通过。独立计算每段 Git blob SHA-1，按完整路径排序拼接 path + NUL + blob SHA + LF；ZIP 清单和固定提交的完整 Git tree 清单摘要均为 `414c62ed95b664c80f748480a1781e3befd2a8b3`（440 项、54262 字节）；路径和原文 Git blob 集合一致。
- **7-08：CLOSED（工程导出专项验收通过）**；原 C/D 历史记录保留，现状态以本条为准。独立 Freedom CI [#1406](https://github.com/ttiaogou/FRDM/actions/runs/47035622887) 登记时状态 in_progress，不以导出专项代替业务 CI 或真机验收。此前 D 批 #1405 已 success，其他第七阶段问题及延期专项状态不因 7-08 关闭而变更。
 
## 最新真机修复批次 A（E-01～E-03）

- 基线 PP `68da1001226505f345f42d126a2ee697b5323d2a`，真机运行归档 20261203-125658-369，12:53:49–12:54:07 正常交接后先反向定位顶部；12:51:00 incident-2870 在入口资料卡过渡、Activity 为空时进入 UNKNOWN_PAGE。普通消息列表寻找招呼入口是合法业务，不列为缺陷。
- E-01：正常已验证交接优先当前视口和正向未读搜索；缺少连续性证明时保留原 durable reanchorToTopPending 覆盖义务，在现有正向边界确认后回访；真正恢复、已有反向回访及跨进程恢复仍走原保守路径。原行去重、身份、延期、返回、边界判定及操作权不变。
- E-02：外层 listview 请求方向及目的固定为同一请求证据，提交/回调/拒绝/延期记录一致；不改手势几何、时长、算法。
- E-03：原入口实际派发后的目标应用新鲜窗口短暂缺 Activity，走原有有界只读到达等待，不授予操作权、不修改指纹和超时；普通消息源页暂态 UNKNOWN 复用现有同任务 READY 唤醒渠道。超时、无真实派发、外部路由仍按原路径处理。
- 回归：在现有 MomoIdentityProfileRecoveryTest（共享 G-PRIVATE/G-GREETINGS 支撑测试）中覆盖原七个未证明锚点情形、跨交替持久覆盖义务、保存失败、进程恢复及入口实际派发/无派发/到期/无新窗口/其他 Activity。保留旧业务安全断言，按明确授权调整正常交接方向预期；既有 CI 和三条黄金入口不变。状态 PENDING（待本提交 CI 与真机复测），E-04～E-07 不在本批范围。

## 最新真机修复批次 B（E-04～E-06，合并 5H）

- PP 基线 `2f39a8a13ee1ec05607f0333d90b22e13871ded0`，批次 A CI #1408 success。真机 20261203-125658-369：4544/8797 正常 CURSOR_RESUME 误报 ERROR；46/48/129/131/135/136/148/150/154 恢复登记/进度误开事故；2870 真正 RECOVERY_TRANSACTION_OPENED 缺少窗口字段，15 个事故均无关联节点树。保留原始证据，不重写历史归档。
- E-04：正常私聊续接由生产者明确 INFO；现有统一恢复管理器承接 dispatcher 结构化观测，等级与文本分离，旧格式按完整 envelope/合法转移识别元数据；真正错误保留原等级。无新增日志系统。
- E-05：现有 Android 截图注册入口同时在真实恢复事件 ingress 取得当前同任务/代次窗口身份，不能确认则留缺失，不用后续窗口冒充触发现场。未知 Activity 仅在严格物理窗口证据存在时允许留证并明确标注，不提升页面指纹或操作权。现有同一截图工作线程与 FIFO writer 保留，低优先级截图不得耗尽最后一份完整截图字节预算；仅允许一个更高优先级等待元数据，复用原时效/窗口检查，封存后拒绝迟到结果。节点触发引用在原事故数量上限内按优先级保留，截图工作线程在原窗口匹配时调用现有无正文节点取证入口，序号/运行/窗口/代次严格匹配，原采样数量/字节/时间限制不变。
- E-06：恢复 dispatcher 记录共享任务/代次/检查点/lane trace 的非终态观测，实际 OPENED/PROGRESS/RESOLVED/INTERRUPTED 仍由原 reducer admission 管理器声明；正常恢复检查点不虚构故障。终态证据在现有 critical lane 保留，进度使用原 warning lane，均不改变事件等级及错误计数。事故存储只按原严格 transaction key 及真实结果合并/关闭。
- 现有 RunDiagnosticsStabilityTest 补充恢复生命周期、等级、优先截图与节点严格关联测试；原 golden 入口、业务流程、手势、指纹、权限及唯一导出入口不变。设备与 CI 验证 PENDING；无有效窗口、超时、平台拒绝、预算/并发限制仍可能导致证据缺失，须如实标注；E-07 不在本批。

## 最新真机修复批次 C（E-07）

- PP 基线 `183539022ecb11836c187872aaafa492a246621e`；批次 B Freedom CI #1411 与源码导出 #274 已通过。E-07 用户明确授权将 2～3 字素簇调整为随机 1～3 字素簇，现行 09 分片及 current 汇编同步更新，历史 original 不改。
- 共享 `DraftSegments.split` 继续使用现有 Unicode 扩展字素簇匹配，使用字素结束位置原样切片；以平台词界及 Unicode 标点/空白优先，候选内通过现有注入的有界均匀随机源选择。无可用词界则在合法字素边界切分，1～3 为硬界；非空单字素保持单次，多字素短文本也分段。无新依赖，词界与字素规则受 Android/JVM Unicode 版本约束，需真机验证。
- 私聊/招呼共用 `AiReplyDraftCoordinator`：每条消息只抽取一份输入分段，在原 send 前 READY 丢失路径继续传递已核验分段，不重抽、不重写，不新增持久化字段。模型消息边界、每段 500～900ms 等待、逐段验证、整条草稿复核、任务授权、发送收据、异常恢复及默认配置不变。
- 在现有私聊黄金入口增加确定性 1/2/3 候选、词界、标点、短文本、组合符、ZWJ 家庭/职业表情、肤色、国旗、变体选择符、键帽、CRLF 及无损拼接断言；共享既有私聊/招呼草稿恢复夹具继续覆盖全部原场景并增加最终复核后 READY 丢失、原分段不重抽、累积前缀与 500/900ms 边界断言。测试归属和 CI 入口不变。施工 PENDING（待实际 CI 与真机）；无范围外变更。

## 2026-12-04 SEND-02 / SEND-03 公共文本发送事务修复（第一次原子提交）

- 基线 PP `31cc0178a9303928c7ef96fd2c4d495927ae36a4`，Freedom CI [47283703704](https://github.com/ttiaogou/FRDM/actions/runs/47283703704) 与源码导出 47283703773 均 success（基线，非本次提交结果）。故障证据：20261204-151148-219 真机导出，15:10:54.764 发送首段手势 DEFERRED/NOT_DISPATCHED，原事务已记 SENT_UNCONFIRMED，随后只读核验 UNKNOWN；输入框仍有草稿。SEND-01 Activity/窗口就绪准入、SEND-04 故障截图及节点树专项缺口留待第二次提交；本批不改门禁。
- 真实文本发送端口明确区分队列接受与手势终态。队列接受保持原持久 SENDING，等待期间新消息观察不得确认、计数、超时转 UNKNOWN 或重发。确切同事务/原代次/原租约的 NOT_DISPATCHED 通过原 SENDING→PENDING_SEND 转移与既有 PendingSendControl 重检通路；两账本按原身份与状态写入和回读，失败继续有界退避且不提交。恢复时复核当前草稿、会话/窗口、实时发送控件及原写授权，保留原文本、分段、模型请求、历史收据。已派发终态仍须新鲜发送证据；派发未知保留 UNKNOWN 与原只读核验，旧/重复回调不得修改其他事务。崩溃前没有持久明确未派发证据时仍不重放。
- 日志使用既有 SEND trace，新增 MESSAGE_SEND_QUEUED/SENDING，明确未派发输出原 MESSAGE_SEND_DEFERRED/NOT_SUBMITTED 并关联 attemptId，账本未复核显式记录；不另建日志或取证入口。独立图片发送链路 MomoPrivateFollowUpController.submitPrivateFollowUpStep 已在无真实 sendAttempt 的 DEFERRED 返回原阶段，MomoSocialAdapter.sendFreedomImage 仅由 onPlatformDispatched 记录尝试；保留已有图片门禁与回归。本批不修改图片业务。
- 回归映射：现有 G-PRIVATE/G-GREETINGS 主入口共享 GoldenRuntimeFailureInjections.verifyDraftChunkRecovery，新增实际 Coordinator 异步 NOT_DISPATCHED、队列期间连续观察、账本状态、原草稿保留、READY 丢失、输入不可见/人工编辑、恢复后重定位发送、重复回调、真实终态后收据，以及异步 UNKNOWN、停止后旧回调隔离。保留所有旧用例及转移断言；没有新增测试文件。CI PENDING，真机 NOT_RUN；本批组合回归不冒充 Android 实际派发或设备验收。

## 2026-12-04 SEND-01 / SEND-04 文本发送精确准入与故障现场取证（第二次原子提交）

- 基线 PP `930c30610a30798eadfe4cef5aa6e8b551b66202`，第一批 Freedom CI [47291702391](https://github.com/ttiaogou/FRDM/actions/runs/47291702391) 与源码导出 47291702401 success。原真机导出 20261204-151148-219：序号 6708，窗口 3725，Activity 未确认，通用最终派发门禁拒绝；6711 附近明确 NOT_DISPATCHED。故障截图/节点证据缺失。保留第一批 SENDING/PENDING_SEND 与真正 UNKNOWN 的原状态保护。
- SEND-01：MomoDraftTransactionController 复用唯一文本发送控件解析，在首次提交及实际平台派发前重新确认原聊天标题、确切窗口/代次、原租约、完整草稿及唯一发送控件/有效边界一致；不持有 Android 节点。MomoSocialAdapter 的原媒体命令能力槽复用为单一精确命令能力（沿用内部类型和文件名），文本命令专用分支必须通过现有 popup/独立遮挡检查、原聊天详情指纹和实时目标证明，才向原 TargetAppReadinessController 提供事务子窗口证明。普通观察、错误命令、其他模式、其他窗口/代次、租约或文本/控件变化均不得继承。没有取消 Activity 检查、赋予全局 READY 权限、推断 Activity 或变更手势算法/坐标/节律；原 Android Activity 只读恢复继续运行，明确未派发仍由第一批现有恢复机制处理。图片、拦截及浏览规则不改变。
- SEND-04：实际最终派发拒绝通过现有 Gateway 回调进入既有 MomoSocialAdapter→recordPageAnomalyTrigger→统一 Incident/截图和 text-free 节点链，单命令一次 TEXT_SEND_DISPATCH_BLOCKED，明确 NOT_DISPATCHED，关联 actionId、任务、运行代次与精确窗口。窗口缺失或变化时不以晚到窗口补证；Activity 为空时仅在生产者明确现场物理窗口证据、运行/租约及时间关联成立时允许取证，标记 ACTIVITY_UNAVAILABLE，不授予操作权。原资源限额、唯一导出、证据 writer 不变。该动作故障以命令为键，原 AiSend 请求生命周期仍负责实际业务恢复与确认；不把某次未派发命令标为消息成功，也不宣称不同请求/命令的 Incident 已合并。设备不支持、切页、预算/时限/平台拒绝时保留缺失原因。
- 回归：现有 MomoPrivateFollowUpRecoveryTest 增加私聊/招呼共享的真实命令能力与 TargetAppReadinessController 正反例；现有 RunDiagnosticsStabilityTest 验证缺 Activity 的精确现场截图/节点关联、错误运行代次、窗口/命令/模式/来源、缺失现场拒绝取证。第一批 G-PRIVATE/G-GREETINGS 共享夹具和全部原断言保留，未新增测试文件、未改 CI。该 JVM/组件证据不冒充真实 Android 窗口/控件采集。新 CI PENDING，真机 NOT_RUN；待实际运行确认文本发送、收据与计数、恢复及真实证据导出，不提前关闭事故。

## 2026-12-04 OCR-P1：正向文字识别与视觉保护证据修复

- PP 基线 `c82c233cc018e775ebdc64704e9950a7ea733a0f`，Freedom CI [47295445686](https://github.com/ttiaogou/FRDM/actions/runs/47295445686) success；仅为修改前基线。真机 ZIP 20261204-163827-454 SHA-256 `49f6121ef0c598745c59ecea2ef357f044c91585d3b940f2d0439b5894e64171`（原始消息、图片与身份不入库）；16:28:46 两条正式文字受误报影响，16:37:34/36 同一正式来信两次 OCR SUCCESS 后判定视觉尾部并延期 BACK，未发起模型请求。16:32 历史收据结算经用户确认正常，排除故障。
- 根因：既有饱和彩色连通域检测将统一裁剪表面及正文抗锯齿当成彩色前景；行级标记阻断文字投影，进而使共享消息类型分类可能变为 UNKNOWN。仅修正 MomoOcrVisualSymbolGuard 的输入证据：不按具体色值/主题枚举；四角同色、四边各至少 95% 同色、同色表面占多数、实际存在足量且占优势的较暗中性墨色时，才分离两个实测端点的 RGB 混合像素（容许一阶整数舍入）。无法由实测端点解释的前景、缺失证据、低置信字符、实际标记及原分量阈值/行级隔离、文本投影、消息分类、方向和业务准入仍按原规则。不是视觉语义识别，也不以 OCR 置信度、文字内容或正式节点名称绕过保护；未知表面、多色墨色、同色图形等仍有识别能力限制。
- 原 ZIP 八张裁剪图的隔离 Kotlin 检测回放：00135/00136/00315/00317 四张纯文字误报区域消失，00115/00153/00283/00286 四张真实视觉/混合内容检测框与基线相同；回放为从实际生产算法提取的检测层，不是完整 Gradle 或 Android 端到端验证。现有 OcrProtectionTest 新增匿名合成像素、真实前景反例、独立文字行投影、缺失表面/墨色证据的组件回归；不删除或修改原断言，不新增文件。关联 G-PRIVATE / G-GREETINGS 的消息读取和 OCR 正向文字证据。
- OCR-P1 VERIFY_PENDING：完整 CI PENDING，真机 NOT_RUN；OCR-P2 未知内容延期语义、OBS-P1 历史归档日志、OCR-V1 主闭环集中验收留后续批次；本批不改业务状态、历史事务、页面指纹、OCR 引擎、配置、手势、发送安全与统一观测系统。

## 2026-12-04 OCR-P2：未决内容与稳定视觉延期的准入边界

- PP 基线 `630ac11319afc2095c6ec02c854b35d5bb41cbbb`，OCR-P1 Freedom CI [47305177538](https://github.com/ttiaogou/FRDM/actions/runs/47305177538) 与源码导出 47305177568 均 success（修改前基线）；设备仍 NOT_RUN。复用 OCR-P1 同一真机事故证据，16:37:34/36 的两次 SUCCESS 未确认正文含义，却产生视觉尾部证明并提前延期。16:32 历史收据结算仍为正常事务，不改历史逻辑。
- 唯一准入所有者 VisibleDraftContext 将 UNKNOWN 从可跨越视觉尾部集合移除：未知最新消息及未知前驱保持 READ_ONLY_RECHECK；已有分类的批次须同一正向聊天行与明确 EMOJI/IMAGE/VOICE/VIDEO 类型一致。稳定视觉证明还拒绝未解决 UNKNOWN、类型冲突及 OCR 可重试失败；不以 OCR 成功、内容为空、AMBIGUOUS 或观察重复单独证明非文本。旧无分类的明确类型调用保持原兼容语义，不放宽任何文字、方向、完整性或发送准入。
- ChatMessageReadCoordinator 原访问、观察 ID、递增采集时间、证据键与无证明清空规则已满足职责，无需改动；AiReplyObservationRuntime 原 READ_ONLY_RECHECK/两次快速复读后有界低频恢复及实际视觉延期页面/租约/检查点/BACK 门禁无需改动。保留合法明确视觉尾部跨越到可信前文以及两次新鲜证明后的无成功计数延期。私聊与招呼共用同一准入；浏览不使用草稿视觉延期，无修改。
- 回归：现有 G-PRIVATE/G-GREETINGS 主入口共享生产准入/Coordinator 证明测试，并在现有私聊 OCR 失败夹具中加入 SUCCESS/UNKNOWN 重复读、原会话低频重检不返回；招呼 Runtime 夹具验证连续 UNKNOWN 无草稿/延期/收据，独立新鲜文字恢复原准入。保留原断言与旧失败场景，不新增测试文件。CI PENDING，真机 NOT_RUN。OBS-P1 归档日志和 OCR-V1 集中验收另批执行；本批不修改统一观测、资源、历史收据、业务状态、页面指纹、OCR 引擎、手势、配置或持久化契约。

## 2026-12-04 OBS-P1：历史收据结算归档日志语义修复

- PP 基线 `17c221e1dffcc4d2dc5e28c21149a6fac4ff64f1`，OCR-P2 Freedom CI [47307129671](https://github.com/ttiaogou/FRDM/actions/runs/47307129671) 和源码导出 47307129573 均 success（修改前基线）。同 OCR-P1/P2 原始真机 20261204-163827-454：16:32:35 历史收据结算已确认、无新配额、继续安全返回，经用户确认属于正常业务；原 seq13041 CHAT_SAMPLE_NOT_PERSISTED 把当前访问未记录样本等同归档写失败，产生虚假 ERROR/Incident。原始用户数据不入库。
- 仅 AiReplyObservationRuntime 的归档观测表达：实际 DUPLICATE 收据结算记录 HISTORICAL_SAMPLE_SETTLEMENT、receiptReused=true、repeatArchiveRequired=false 和现有捕获标记；不推断此前是否已归档。完成返回处只报告 SAMPLE_CAPTURE_STATUS，不以 currentSessionReadCaptured=false 推断调用或失败。实际私聊归档调用抛出异常才报告 CHAT_SAMPLE_CALL_FAILED；正常返回非正序号记录 CHAT_SAMPLE_CALL_NO_INDEX，既有成功分支保留。底层 sample_archive_entry_write_failed 等真实写入、封存故障仍由原归档所有者报告；不改严重度推断、Incident、截图、节点、预算、导出接口或持久化契约。原 Int 接口的零值含无活跃归档会话等情形，正序号也不是独立磁盘持久化证明，本批不改变该接口。
- 扩展既有 G-PRIVATE 历史已结算恢复回归：原检查点、收据、计数和返回门禁断言保留，追加无重复归档调用、结算日志 INFO、无伪归档故障；未新增测试文件。CI PENDING，设备 NOT_RUN。OCR-V1 集中验收另批执行，不提前关闭设备事故。

## 2026-12-04 OCR-V1：集中退化注入与交付核验

- PP 基线 `89362ff8e424e4a9ebc328792dd4051dfcc969ff`；OCR-P1 [47305177538](https://github.com/ttiaogou/FRDM/actions/runs/47305177538)、OCR-P2 [47307129671](https://github.com/ttiaogou/FRDM/actions/runs/47307129671)、OBS-P1 [47309799983](https://github.com/ttiaogou/FRDM/actions/runs/47309799983) Freedom CI 均 success，三批源码导出均 success。设备仍 NOT_RUN；原故障 ZIP 的实际安装构建 SHA 不可证实。
- 本批只扩展已有测试及证据映射，生产代码零修改：OcrProtectionTest 复用 P1 匿名合成像素正反例，将真实 guard/token/projection/parser 结果送入原 mergeOcrClassifications，证明正向正式行文字进入有效序列，视觉误读仍为 UNKNOWN 且无 AI 输入；不将无独立证据的同一行文字与表情猜测为可信。P1 原始 8 张裁剪图的隔离检测前后对照已记录，原始数据不入库。
- G-PRIVATE 原 UNKNOWN 复读测试增加原窗口新鲜文字恢复及实际草稿入口证据，并注入归档无序号与抛出异常；经过原 Runtime 和真实日志分类/Incident 触发策略区分正常无序号与真实异常。原已结算历史收据回归追加真实 Incident 策略无触发断言；保留原收据、计数及返回断言。
- G-GREETINGS 复用既有 UNKNOWN 恢复夹具，新增独立明确 IMAGE 证据正例：UNKNOWN 不累计、同一观察 ID 不累计，第二次独立明确类型才能经过原 Runtime/flow/port 申请延期，不生成草稿/收据或成功计数。此为授权调用边界组合测试，非 Android 实际 BACK 验收。business_capability_evidence.json 将现有招呼主入口纳入 OCR 能力映射，不新增入口、测试文件、CI job 或断言排除。
- 回归结果与交付：前三批 CI 已通过；本批 CI PENDING，完整源代码退化变体重跑尚未执行（不得临时回退 PP 或操作未授权分支），Android 真机 NOT_RUN。P1 的隔离检测回放不能替代完整 OCR 引擎、私聊/招呼发送确认及返回设备验收。原故障仍待设备复测；复杂背景、始终 UNKNOWN 的真实表情可能持续只读重检、原归档 Int 不能独立证明落盘等已知限制保留。不得将未验证能力提前标记 PROTECTED。

## 2026-12-04 SW-P1/P2/P3：消息列表可读性与独立页面切换故障

- PP 基线 `07c993ea2c1b3995bac87a5d8179eef2bd34da8d`。真实设备 20261204-173633-338 导出 SHA-256 `46e7ac49564203b089bb7e8319c0160e6bc71800554ed6b2e5d52ce72555eecc`，第一轮 17:35:26 至 17:35:55 浏览切换消息页，incident-345 与 page-4/5/6（消息底部 Tab 及 bubble 选中、唯一可见的会话 RecyclerView 启用、有效边界、9 子节点、scrollable=false、无前后滚动 action）。原消息列表识别及提取均错误地把可滚动作为可读前提，直接导致结构条件不能满足；原安装构建 SHA 不可核实，截图缺失，未确认其他独立根因。反向切换未报告真实故障，纳入对称保护，不按假设修改记忆、恢复或任务路由。
- 在既有 MomoChatListSessionPolicy 共享可读条件，Inspector 与同窗口 Extractor 不再依赖 scrollable；保留精确 ID/class/祖先、可见、有效边界、启用、非空、原唯一性及完整检查、两条原选中导航路径、冲突拒绝和当前窗口校验。诊断名称对应可读语义；真实前后滚动能力继续独立来自原 actionList，手势/边界算法及任务操作权不改。无新识别路径、文件、状态或调度器。
- 现有 PageRecoveryHandoffTest 使用匿名结构事实、生产可读策略、分类器、入口路由和真实 RunSessionCoordinator/TaskCoordinator，覆盖两个启动入口、四次双向切换、过渡只读、旧代次拒绝、旧租约失效、新 owner 启动与唯一写入路由；保留原断言，映射 entry/ownership/recovery，关联 G-PRIVATE / G-BROWSE。此为生产组件组合回归，不是 Android 节点树直接执行、真实业务发送或图片浏览验收；原故障回放与修复后设备测试仍待执行。
- 基线 Freedom CI 47311728248 已失败，business:compileTestKotlin 中 PrivateMessagesGoldenClosureTest.kt:3457/3458 messageReads 未定义，非本故障，未越权修复。基线架构及两个 APK 构建 job success，源码导出 47311728227 success。本批 CI PENDING，真机 NOT_RUN，正式交付 BLOCKED，未宣称修复通过。

## 2026-12-04 SW CI 接续：修复既有 OCR-V1 测试编译阻塞

- PP 基线 `cfc0381062422c5f7b4f1cb81df8b8b52f08dfd9`；Freedom CI [47313516828](https://github.com/ttiaogou/FRDM/actions/runs/47313516828) 的架构检查通过，Groups 2–3 在 business:compileTestKotlin 失败（PrivateMessagesGoldenClosureTest.kt:3457/3458，messageReads 未定义），与前一基线 47311728248 同一错误。
- 仅修正 OCR-V1 恢复批次构造中 FakeChatPort 实例计数器的作用域为 port.messageReads；读取计数仍由原 readRecentMessages 递增，时间与观察批次 ID 仍随实际读取变化，保留全部断言、生产代码与 SW 修复。未新增/删除文件。新 CI PENDING，真机 NOT_RUN，待完整门禁通过。

## 2026-12-04 BR-P1/P2：动态详情备用指纹与全屏视频返回

- PP 基线 `1e1b4ea716e8f8ee7cdde7ac753ea726c9fbe692`，Freedom CI 47314340200、源码导出 47314340057 均 success。证据：183155-840 两轮的 LuaViewActivity window 67/g14 与 71/g17；三图完整节点树 73/131/131 节点，评论面板载入后 launcher top 从 2112/2340 变为 1841/2340，后者不满足原 .84 底部带，作者头部与主列表仍同一页面壳。视频 182934-510 的 page-2/3/6（94/108/108 节点）一致呈现 LuaViewVideoActivity、全屏 lua_global_media_view、两个顶部 tab 与右上 publish 图标；原安装 SHA 未核实。
- 普通详情保留原四控件首选路径，新增独立于评论控件、位置、头像及完整右侧双控件的备用路径：唯一返回槽、作者双行区域、至少一个唯一右侧操作槽与同一全页壳内兄弟主列表；快照不完整、歧义、首页冲突不授权，主/备使用原同一语义 signature，记录路径。视频使用独立 VIDEO_VIEWER 语义及窗口指纹，当前视频 Activity 只作为附加边界，需全屏媒体容器及顶部双 Tab 或发布入口；无媒体证据仍不确认（不能根据当前证据证明无媒体的导航组合唯一）。复用原浏览页面安全检查、详情载入/停留、两次恢复观察、返回前指纹复核、BACK 与原列表位置验证；不触发图片翻页。未新增状态机/手势路径，不修改未知来源事件分类、首页恢复、截图系统及全局指纹规范。
- 现有 PageRecoveryHandoffTest 验证主备选择、缺失/冲突/错误包名/不完整快照拒绝；BrowseGoldenClosureTest 增加普通详情与视频恢复、无图片读入、旧授权门禁和原列表位置闭合组合回归。保留全部原断言，不新增测试文件。结构事实来自真机脱敏节点树，但自动化用例为策略与生产 Runtime 组合，不是 Android 实树执行或实际 BACK；CI PENDING，真机 NOT_RUN，故障未关闭。

## 2026-12-04 BR-P3/P4：首页刷新目标定位与未知来源事件

- PP 基线 `d5bbef69292a86dbd42d0add5d93ef82c5e979cd`，BR-P1/P2 Freedom CI 47320959813、源码导出 47320959888 均 success。证据包 182934-510 SHA-256 `19ab21060140dd78e67c5a1b246ee859978770f07ec3fd9f91744dca3dbbfb7a`：seq458 18:28:56 原列表位置不匹配启动刷新恢复，seq471 18:28:58 首页识别成功但无点击范围；page-4/5 window28 均有可见、启用、可点击的 maintab_layout_nearby FrameLayout（0,2194,216,2340），tabwidget 五子项，page-5 label 位于 85,2291,131,2325。两树 TIME_BUDGET 截断，非精确故障触发截图；不能确定旧检索当时是扫描预算耗尽还是快照变化。原安装 SHA 未核实。
- 既有 MomoNavigationController 首选当前根按已配置准确 Home ID 查询，唯一候选必须同窗口/包名、真实 FrameLayout、可见启用可点击、直属可见启用 tabwidget，且目标在底栏与显示范围内、包含已确认标签、满足既有尺寸/底部带限制；保留原标签祖先检索兼容路径并补启用条件。适配器检查后再次验证窗口，不复用坐标；原双击、刷新次数/回执/稳定列表验证不改。恢复 REFRESH_DYNAMIC_FEED 时原准备 deadline 被清零，只按原超时重置缺失准备窗口，不重置尝试计数。精确 ID 查询仍受平台 API 结果限制。
- seq156/157 与后续滚动/点击为 UNATTRIBUTED_TARGET_INTERACTION/SCROLL；缺少独立触摸证据与唯一自注入匹配，不能判定人为或自动。保留原来源账本和安全门禁，修正浏览诊断与全局触摸主体措辞；首次未知通知仍进入只读恢复，已有事务的后续无独立触摸、无明确外部/物理来源通知只维持既有观察，真实 UNKNOWN/冲突页面、触摸及明确来源仍走原安全处理，不模拟触摸结束、不改原阶段与目标。不改 Core 输入来源分类与 AI 业务。
- 现有 PageRecoveryHandoffTest 加入真实匿名首页几何与错误窗口/控件/区域反例；BrowseGoldenClosureTest 扩展真实分类器、Runtime、租约及重复未知通知后的稳定复核，真实失败采样仍使证据失效。保留原断言及文件，不新增测试入口；组件测试不等于 Android 节点定位、双击和真机续接验证。CI PENDING，设备 NOT_RUN，BR-P5/P6 与全局指纹规范另批执行。

## 2026-12-04 BR-P5/P6：全局故障截图证据链与集中回归

- PP 基线 `073cf6e3855fc5975e636ac3be0efcda005f715e`，BR-P3/P4 Freedom CI 47322646898 与源码导出 47322646659 success。复核四份原始导出：173633-338、未修复版本、182934-510、183155-840。共 53 个 incident，21 张截图、32 个缺失（不等于 53 个独立业务故障）；包括私聊和浏览、启动与交接。缺口：遗留日志无真实触发窗口、CAPTURE_WORKER_BUSY、ACTIVITY_NOT_CONFIRMED、CAPTURE_CONTEXT_CHANGED、PLATFORM_CAPTURE_UNAVAILABLE、RUN_NOT_CURRENT；18:28:58 首页定位等待没有独立 typed incident。故障瞬间平台拒绝/切窗不可事后补造。
- 同一 RunDiagnosticsManager 入口为具备明确任务与当前运行代次、无冲突生产者上下文的 typed 页面失败补实时窗口（由现有 Android 注册再次确认租约、目标包、窗口），不覆盖 OCR/模型/发送/消息读取或既有字段。允许严格匹配物理窗口且 Activity 未知的 owned fault，复用原节点异常捕获、原始 incident 及唯一 AI 导出。无真实上下文仍标记不完整，禁止将近邻截图当现场。首页安全点击范围失败新增 typed 导航事件，理由变化才记录，不修改业务决策。
- 截图关联在实际平台 frame 回调处重新检查原 run/lease/window/代次/浮层及 5 秒触发时限；错误/过期 frame 丢弃并保留原因。已匹配帧不再因后续 PNG 编码期间切页被丢弃，写入仍受原 ticket 封存隔离、原单 worker、8MiB/32MiB 容量限制；同优先级明确 owned fault 可使用现有空闲等待槽，第三个仍明确拒绝，不新增队列、定时器或截图缓存。AI evidence 对严格的 window-only 触发正确标明 CAPTURED + ACTIVITY_UNAVAILABLE；其余不完整上下文仍未验证。Android API、截图速率、窗口瞬时变化、停止/封存及资源限制仍可能缺图。
- 集中回归沿现有 RunDiagnosticsStabilityTest、PageRecoveryHandoffTest、BrowseGoldenClosureTest 及私聊/招呼黄金闭环门禁，不新增测试文件、不删除断言；新增三任务同一入口/窗口缺失与不完整拒绝/AI 导出、同级有界等待槽用例。前两批已通过 CI；本批 CI PENDING、真机 NOT_RUN，未执行真实 Android 截图、故障回放或退化注入实跑，不宣称 100% 截图成功或最终验收。全局页面主备指纹规范保持未改。


## 2026-12-04 EX-A/B/C：统一导出交付事务修复（第一批）

- PP 基线 `92a4375920668cfb1c2b5f6a91de6b04e3ff0f12`，Freedom CI 47324507982 success。设备报告目标 ZIP 0 字节；源代码确认原 Activity 内存事务在重建时可能丢失、目标创建后写入失败/回读失败可遗留无效文件；具体真机触发尚未证实。最新截图修复未直接改保存逻辑。
- 保留唯一综合导出入口与原封存/CRC/SHA-256/源指纹清理门禁。现有归档管理器在应用私有目录原子发布单个待保存快照及凭证；Activity 保存 picker 文件名并按精确匹配恢复，复制前校验长度与 SHA-256，记录复制字节数并回读校验长度与哈希后才清理。进程重启不使用旧展示日志水位，防止误清新日志。显式重试原快照，重新导出显式替换旧快照；取消/失败保留单个快照，不积累历史。明确无效的 ACTION_CREATE_DOCUMENT 目标尝试通过提供者删除，不能删除或回读不可确认时明确提示；进程被杀时平台仍可能留下未完成文档。
- 既有 RunDiagnosticsStabilityTest 补充真实打包/持久化凭证/重建读取/旧 token 拒绝/零字节回读拒绝/写失败保留/精确重试/损坏源不打开目标/单槽回收。Android 生命周期及真实 SAF 提供者需真机复核，CI PENDING、设备 NOT_RUN；完整统一观测及集中退化验证在 EX-D/E 另批处理。


## 2026-12-04 EX-D/E：统一导出观测与集中退化保护（第二批）

- PP 基线 `f96c98e1c052b13a5743d35e3cd2367839fe325b`；第一批 Freedom CI 47332599499 与源码导出 47332599596 均 success。设备报告的目标 ZIP 0 字节具体触发仍未证实。
- 现有 SessionSampleArchiveManager 提供只读阶段观测契约，MainActivity 按实际 prepare/pack/publish/picker/恢复/写入/回读/清理/终态报告。统一使用原有有界展示日志及原真实运行的 recordInputForRun（仅该运行仍接受事件时）；无运行不创建虚假 run，导出为非页面故障，无窗口/节点/截图伪造。以生成的匿名事务 ID 关联同一运行中的 EXPORT Incident，精确重试/成功/取消推进原生命周期；明确非页面故障在原截图入口标 CAPTURE_NOT_APPLICABLE，节点状态注明 NON_PAGE_EXPORT_TRANSACTION，不占业务截图 worker。实际 copy 字节数与实际回读字节数/哈希分开，未取得的值为 UNOBSERVED；拒绝回调、取消、缺 URI、明确失败、回读未知和清理部分失败区分。记录不含 URI、源路径、聊天文本或异常原文，不增加日志文件、队列、容量或导出入口。
- 已封存待保存 ZIP 不改写；打包完成后产生的阶段记录保留在原展示缓冲，下一次新综合导出可纳入；重试仍交付原字节。无活动运行时展示记录为现有进程内有界记录，进程被强杀后可能丢失，未新增持久日志体系；真实 SAF 提供者和 Android 生命周期仍需真机验证。
- 复用 RunDiagnosticsStabilityTest 增加真实 copy 后 close 失败、0 字节/截断/同长度篡改回读、读取异常、验证后变化源拒绝删除、观测匿名关联及未知字节区别、非页面故障不申请截图和精确重试终态测试；保留第一批测试与既有 CI 入口。架构检查补充实际回读观测先于验证、原 run 精确入口及独立显示缓冲；现有业务能力证据 diagnostics 已关联该套件，不新增入口。CI PENDING，设备 NOT_RUN，退化注入为待 CI 执行的生产组件测试，不冒充 Android 真机。EX-F 留真机验收。

## 2026-12-04 DC-01：动态卡片点击范围与误入地点动态恢复

- PP 基线 `a3c17d27e6f2101ac4b434d775957a5014b586be`（Freedom CI 47347276781 success）。证据：异常，进入地点动态了-151.zip seq316/328/347/357，第二次点击后账本 ATTACHED（源 g15 → 目标 window367/g16）；page-2/3/4 完整 127 节点，地点标题栏（两 ImageView、中央 TextView）、相邻主 RecyclerView、首个地点信息行及地址图标；正常闭环包及图片停止包的首页节点树截断，未能证明所有普通动态正文、广告或直播内部结构。安装 APK SHA 未确认。
- 保留旧广告/直播/普通候选内容分类。在现有选择器中仅对完整、同窗口、限量扫描的候选，依据作者/正文/互动区兄弟关系选择有文字证据的宽正文叶节点，排除媒体、作者、地点、互动、未知独立节点及重叠区域；不从整卡空白或图片猜测入口。正文语义与真实点击目的仍须设备验证；没有可确认正文的卡片（包括纯媒体）暂时跳过，不排除有安全正文的地点打卡动态。卡片全树匿名 SHA 与窗口/源列表快照绑定；复用 GestureExecutionListener.isDispatchTargetCurrent 在实际平台派发前重选并比较，失配拒绝旧坐标，原手势算法、参数、广告/直播分类及普通详情指纹不变。
- 通过既有统一入口转交已附着的 SelfNavigationTransition；Runtime 原会话所有者仅在实际派发记录源窗口与时间，完成回调与账本关联共同证明当前访问，非持久化、非新协调器。地点页单独按真实结构识别（非普通内容）；仅相同任务、运行代次、源访问及目标窗口/代次证据可进入原只读复核，BACK 仍经现有页面安全/操作权/租约门禁，派发后清除访问票据、进入原列表位置验证，不重复 BACK，不计为正常详情。无归属、遮挡、未识别、切窗继续只读。独立触摸使该证据失效。未修改其它页面、规范、发送或恢复架构。
- 既有 PageRecoveryHandoffTest / BrowseGoldenClosureTest 新增正文安全区重叠、不完整、链接/无正文拒绝及地点访问关联、错误代次、双样本、原列表保留验证；几何取自地点页普通行，文字标签为合成；不是完整 Android 首页树或实际点击重放。CI PENDING，真机 NOT_RUN，独立退化注入 NOT_RUN；DC-02 评论按钮纵向位置和 VIP 作者结构留待下一次提交。

## 2026-12-04 DC-02：动态详情评论入口与作者标识稳定性

- PP 基线 `edc47b6841d443a3be8e81db53423aa582958ce1`；DC-01 Freedom CI 47355731164 success，源码导出 47355731056 success，CodeQL skipped。图片动态停止了-207.zip SHA-256 `bd2e490ad54ed6331e3face42332a3bb73ec355b5023f30499a9266915b5cb3a`，page-3/4/5/6 完整 68/126/126/126 节点，评论 FrameLayout 由 (809,2112,1042,2227) 移至 (809,1841,1042,1956)，直接 ViewGroup 下 icon 与 TextView 结构不变；作者 ViewGroup 内上层姓名区域新增独立 LinearLayout/VIP TextView，下层信息行仍为独立直接 TextView。正常闭环-213418-767(1) page-3 90 完整节点、183155-840 三图 73/131/131 及嵌入视频两份 172/120 导出节点支持相同页面壳结构；地点页完整 127 节点不具独立浮动评论入口。文本脱敏，评论文字由截图佐证，安装 SHA 未核实；推荐面板与位置变化同期出现，不声称已证实布局因果。
- 现有 MomoDynamicDetailFingerprintPolicy 复用同一次 inspector 可见结构事实：原评论锚点取消固定纵向 84% 限制，保留尺寸、右侧、有效屏幕边界、唯一性、主列表外独立容器，进一步校验直接图标/评论文字同一局部组；作者备用路径用上层姓名区与独立下方信息行的父子/几何关系，不计昵称旁任意附加标识的 TextView 数量，仍拒绝缺行与歧义。原主备路径标识与窗口身份签名不变；新增同一全页 FrameLayout 的主内容 ViewGroup/唯一 RecyclerView 与直接兄弟外部评论入口路径，不要求顶部存在；首页或地点动态结构冲突拒绝，包名、快照完整、窗口代次、操作权、弹窗、BACK 与原列表位置验证不变。没有变更 DC-01 选卡、全屏视频识别、图片翻页或全局规则。该备用路径基于已观测结构，但真实遮挡及未见页面排他性仍需设备验证，主列表和评论同时丢失不确认。
- 现有 PageRecoveryHandoffTest 扩展实际生产几何/层级策略，覆盖 2112 与 1841、正常姓名与 VIP/新增标识、顶区缺失、缺行、评论缺失/重复/位于列表内部、页面壳错配、包名与快照不完整；保留原主备、全屏视频及 BrowseGoldenClosureTest 原阅读/返回闭环，未新增测试文件。结构用例为匿名事实与由截图补充的固定控制标签，不是 Android 实树执行或真实遮挡回放。CI PENDING、设备 NOT_RUN、独立退化重跑 NOT_RUN；不得宣称事故已关闭。全局主备指纹治理仍单独执行。

## 2026-12-04 DC-R1：普通动态正向结构识别与容器剩余区域点击

- PP 基线 `0fedb48f95387f1d3a9e1a7dec36583defe708c9`，Freedom CI 47358079137 与源码导出 47358079132 success。审计对应完整生产源码导出 440 份源文件，旧分类调用仅见 Selector、SocialBrowsePort、MomoSocialAdapter、AndroidAccountBrowseWorkflow。故障 230024-548：持续无候选、无实际点击，DC-01 将正文文字/宽度/首节点/叶节点等设为强制准入，实际 AutoJs6 普通卡片正文 View 无可访问文字，纯媒体也存在。原安装 SHA 未确认；无现场截图/树，不能逐张证明具体拒绝分支。
- 使用 2026-12-04 五份 AutoJs6 动态主页完整子树（23_12_25 SHA256 6d7f058109bcaff70fd8a1e907e610b445a74a2c812fc2f8146de23a5400809c；23_13_24 5f25199791566d11707e75e0a192f7259b6770aafe6618fab292c28252850adc；23_13_42 9a78d845a72a1af4669d3ed8bd46cc328031f214afb0dbf6edae890bbe9988da；23_13_51 83d03fca3f1ceb81d4a6fb7487ffe466ddcb42ffd8a0c8405fbe3cd187fc8f4c；23_15_05 763b22a02df6d040431aa626ce2befa472f6dda25d7a0062e79fe34a71e34f9c）。11-27 文件为招呼页，不用于动态识别。16 棵直接子树含滚动裁切/重复采样，11 普通、5 非目标（1 广告、2 聊天室、1 直播、1 群组）。原始用户文本不入库。
- 删除旧文字标记、广告 badge 二次遍历、直播/广告/未知分类与业务枚举及分类统计日志，不保留黑名单旁路；用普通卡片 FrameLayout/内层 ViewGroup 及同一互动栏中至少两个图文 ViewGroup 和两个含图标的 FrameLayout 控件等正向层级关系确认，不要求固定节点索引/总数、文字或媒体数量。完整同窗口事实允许不可见节点提供结构证据，只有实际可见有效边界才参与几何。未确认容器直接忽略，不分类。
- 卡片有效边界扣除可见独立交互节点（含头像、昵称、徽标、身份、点赞、评论、招呼、更多、独立媒体等；普通内容 View 不作为强制目标，唯一结构确认的普通内容入口不视为独立控件），非交互正文和空白保留，剩余矩形按原面积选择一个有效范围，仍经原手势内收/屏幕边界/派发前重扫复核及原地点误入恢复。无法从树确认的自绘地点区域或未来复用结构的卡片不保证可区分；需真机覆盖。明确区分未确认/扫描不完整/无安全区域，连续无推进故障取证留 DC-R2。保持 DC-02、动作参数、时间节律、任务授权、配置及持久化不变。
- 现有 PageRecoveryHandoffTest 原正文白名单断言按授权迁移为真实正向/区域排除契约；固定五份匿名几何与结构 preorder（无文字、资源 ID 或个人数据，解压 SHA256 2f73cc6642582386a4530a20d26b2b080339e8fbc3cd2620610e0bffc75029de），16/16 结构分类及符合原尺寸的 6/6 生成区域在隔离 Kotlin 生产纯策略回放通过；新增完整性、独立控件无相交、覆盖整个区域拒绝、附加独立控件只扣除区域、正文链接、移除互动栏反例，保留原其余回归。Android 节点扫描、实际手势、完整 CI、真机及独立退化验证仍 PENDING/NOT_RUN，不宣称闭环通过。无新建或删除文件。

- DC-R1 提交后补充验证纠错：完整导出 332e87a 的 440 份源文件发现 AccountBrowseAndroidModels.kt 中无调用者的旧 FeedCardSelectionInspection 分类数据类，删除该定义（不删除文件、不触及弹窗 advertising 字段）。真实 23_15_05/1 正文 View 同时有 CLICK/LONG_CLICK，原 otherInteraction 错将共址长按当成独立单击目的，集中反例回放 requireNotNull(body) 失败。修复原节点事实提取：共址长按不排除单击普通入口，长按专用、可编辑、上下文、checkable、滚动及 ClickableSpan 等仍作为独立交互证据；全部 16 样本由同一原始文件重新提取对应事实，脱敏 fixture SHA256 bb8518552ec0ee9864ac4a855c1408be4698caf974fcbdb1f7e56e412bee875e。隔离 Kotlin 回放 16/16、6/6 尺寸合格候选及独立区域相交、附加控件、全覆盖、缺互动栏、正文独立动作反例全部通过，补充正文正常单击区域保留断言。因已推送前一原子提交且禁止强推，另以独立纠错提交接续；完整 CI/Android 真机仍待验证。

## 2026-12-04 DC-R2：动态选卡连续无推进与统一故障取证
- PP 基线 `aba4f611a72df234f8bd0c97e14d792fd6a5d3de`；Freedom CI 47370326114 success，完整源码导出 47370326295 success。下载对应四 TXT，逐文件字节长度及 SHA256 核对 440 份生产源码；广告/直播仅剩底部导航语义、独立弹窗安全处理及关闭语义证据，未见旧动态分类日志；不删除其他职责。
- A/B：原选卡准入、几何、排序、派发及恢复保持不变。独立诊断结构化阶段 STRUCTURE_UNCONFIRMED / SAFE_REGION_INSUFFICIENT / SCAN_INCOMPLETE / PRE_DISPATCH_INVALIDATED / NO_ELIGIBLE_CONTAINER / FEED_NOT_READY，允许同次多原因，记录顶层读取缺失和候选最终失效；不将非目标容器分类。C：同运行选卡无推进跨复查/滑动累积，第三次观察触发一次 WARN，普通观察 INFO；详情稳定确认才关闭此选卡诊断事务，退出/重置中断。阈值仅取证，不改变任何业务时序；后续观察保留同 trace。
- D：实际扫描窗口/失败点窗口、运行、任务、事务、派发动作及阶段进入唯一诊断入口；仅现有 lease/run 入口确认相同窗口代次才标记为现场；拒绝缺失/过期窗口的截图及节点关联，保留明确缺失原因。仍依赖现有异步截图和有界节点树机制，不能保证内容未变化或 Android 采集成功。统一 Incident 事务及导出不另建。
- E：现有 BrowseGoldenClosureTest 增加混合阶段、跨轮连续计数、阈值、同事务详情确认、代次及中断反例；RunDiagnosticsStabilityTest 增加实际存储入口的严格窗口/截图拒绝、节点树触发序列/代次及终态关联测试。完整 CI PENDING，真机截图/节点树与独立退化变体 NOT_RUN；既有回归不删除、不放宽。无新增/删除文件。

## 2026-12-04 DC-R3：普通动态内容媒体入口安全区域语义
- PP 基线 `15a355e57686d88d93b652a68d8aca6934c0b987`；Freedom CI 47374401266、完整源码导出 47374401050 均 success。授权限媒体内容正向识别与安全区域，不修改视频返回详情续接、页面指纹、手势、默认配置、运行调度、观测或导出架构。
- 重读 5 份 12-04 AutoJs6 动态列表原始节点树，16 个当前可见列表直接子树（含裁切/重复），可见媒体入口 22 个：普通动态作者分支与已确认底部交互栏之间的内容分支，非交互网格/行容器内可点击 FrameLayout 与等边界非交互 ImageView 海报；不要求正文、固定索引、媒体数量、关键词或媒体类型。只对完整正向确认且可见、启用、逐级边界包含的媒体入口免扣除；其他独立动作（包括媒体内覆盖控件）仍扣除。未确认的结构只保留原安全策略，不排除整卡。未取得能独立证明实际视频列表入口类型及其导航结果的带标签样本；同结构视频海报适用，其他视频结构不猜测放行。
- 使用校验原始长度/SHA256 的 440 份生产源码导出，从实际 MomoDynamicCardSelector 提取不依赖 Android 的生产结构/几何逻辑并与原 ScreenRect 编译回放；修改前 0/22 媒体区域完整保留，修改后 22/22；16 份卡片分类、11 普通动态、6/6 原尺寸合格候选不变。覆盖控件区域扣除、未知海报、独立交互属性及扫描不完整反例通过。现有 PageRecoveryHandoffTest 匿名真实结构回放迁移媒体区域的旧排除断言为正向保留，保留其他独立控件全部负向断言、原始语料 SHA、尺寸及识别断言，新增上述反例。归属 G-BROWSE 选卡入口阶段。
- 全量新版本 CI PENDING；实际 Android 节点采集/派发、直入图片/视频后 BACK 及列表位置恢复 NOT_RUN。视频 BACK 落到普通详情的既有续接缺口单列未授权，不在本次修改。无新增/删除文件。

## 2026-12-04 DC-R3-C：按指定禁止控件区域扣除，取消内容入口前置识别
- PP 基线 `7a81f79e2e7489cf79f8191a68b8182c6aa2a9fd`；Freedom CI 47377595792、完整源码导出 47377595832 均 success。本条依据用户明确修订的安全区域契约，取代上一条 DC-R3 媒体结构豁免及任意独立交互节点默认扣除的旧契约，历史记录保留。
- 保留原普通动态正向确认（相同根/壳/交互栏条件）、节点扫描完整性、候选尺寸、最大安全矩形、目标指纹/派发前重检、租约、现有内容页识别及 BACK。删除 confirmedMediaEntries 和正文例外判定；作者信息分支由首个作者结构定位，扣除其头像、昵称、身份文字/图标、VIP 和独立控件的实际可见区域（包含无点击属性的已定位头像/文字/图标）；复用普通动态识别得到的底部动作栏，扣除互动控件实际区域，非控件空白保留。其余区域不依据媒体类型、节点类名或交互属性缩减；不新增内容类型、广告直播过滤、媒体前置条件或卡片准入条件。普通动态识别未确认仍禁止点击。新的作者布局/位于已知角色分支以外的禁止控件未有样本证明；不得将已知结构回放等同真机覆盖。点赞等已确认底部互动按钮继续排除。
- 本地校验前版生产文件 Git blob 7b5571401d55d972f9ae9993844e606365b39350；新生产文件 Git blob b42428040f6003f1f834bc1ec50c4048bd336989。提取生产结构/几何逻辑及原 ScreenRect 编译，基于 5 份原始节点树的 16 个直接子树：普通动态 11、尺寸合格 6、可见媒体区域 22/22 保留；11 个普通动态剩余区域面积用独立禁止控件边界网格精确核对。6 种内容变体（新可点击节点、海报类名、交互属性、正文交互、任意可点击节点、未知内容子树）区域不变；6 个指定控件/识别反例通过（头像移动、覆盖整卡、无点击属性头像、无点击属性身份图标、底部控件移动、移除底部指纹）。前版同一回放对内容变体失败，修正后通过。沿用 PageRecoveryHandoffTest 的原始语料与 SHA、全部普通动态分类及尺寸断言，按新契约迁移不再成立的任意内容排除断言，强化实际指定控件及几何补集验证；归属 G-BROWSE 选卡阶段。
- 新版全量 CI PENDING；Android 实际触控、其他作者布局兼容、图片/视频实际进入及返回闭环 NOT_RUN。未授权的视频返回普通详情续接覆盖缺口保持原状。本次无新增/删除文件。

## 2026-12-05 DC-R4：地点动态布局补覆盖与地点/全屏视频稳定后直接返回
- PP 基线 `f1cfe85ecf65e4157545444d088e937e37b52404`，前版 Freedom CI 47383506061 和完整源码导出 47383506052 均 success；本次仅授权地点动态识别补覆盖、地点和视频不阅读停留，保留普通动态容器与选卡规则、其他页面指纹、手势、授权、恢复及列表位置确认。
- 01:32:30 的 121 节点原始布局显示地点动态标题栏仅左返回图标+标题；保留旧三节点路径，增加严格两节点路径，其他地点列表、首行地点名称/地址/方向图标、包名、扫描完整性判据不变。地点动态继续复用当前卡片访问关联、连续稳定采样和返回前窗口复核，归属不成立时清零稳定计数，仅只读重检。
- 01:33:22、01:33:43 的两份 108 节点布局为既有全屏视频结构；节点文件未携带 Activity，现有视频 Activity 门禁不变。视频连续稳定确认后不采样随机阅读延时，按零延时调度现有详情返回步骤，保留实际 BACK 前复核、授权、派发回执及原列表位置验证；重稳定后同样零延时。普通详情与图片停留、图片翻阅不变。未引入选卡前置内容识别或新导航通道。
- 实际生产文件 Git blob 核验后提取地点/视频结构识别方法及页面类型停留策略进行本地 Kotlin 编译回放（Android 节点事实和屏幕环境替身）：新地点布局旧=false、新=true；缺失标题/左返回、异包、截断均拒绝；2/2 视频布局在注入匹配 Activity 时通过，错误 Activity 与截断均拒绝；地点/视频 0ms、随机回调 0 次，普通详情/图片正常调用原策略。既有 PageRecoveryHandoffTest、BrowseGoldenClosureTest 增加对应断言，未删除既有断言。
- 本地回放不等同 Android 真机或完整 APK；本版 CI PENDING，实际页面稳定、BACK 和列表位置闭环 NOT_RUN；视频 BACK 落入普通详情而非列表的既有续接覆盖缺口未扩展。本次无新增/删除文件。

## 2026-12-05 DC-R5：媒体 BACK 落入普通动态详情后的原事务续接
- PP 基线 `9ae165772a6619340a2fa284dcd71743faeecb47`，Freedom CI 47392281606 和完整源码导出 47392281701 均 success。承接 DC-R4 已披露的剩余生产覆盖缺口；仅修正媒体返回普通详情的续接，不改选卡、安全区、页面指纹、手势、地点事务和既定阅读时间策略。
- 原 checkFeedListReturned 只允许图片 Activity 返回 DETAIL 时重新进入 WAIT_FOR_DETAIL_LOAD，遗漏已确认的全屏视频 Activity。复用现有 SocialBrowsePort Activity 适配职责及 AccountBrowseRuntime 原事务门禁：BACK 派发需要目的地验证时保存实际已复核的来源 Activity；图片/视频返回新的已确认普通详情时，要求当前 WAIT_FOR_LIST_RETURN、有效运行、无用户触摸、无待验证检查点、保留原列表指纹/位置快照、非空且不同于来源列表和媒体的当前指纹、正确包名及有效窗口。该判断仅允许阶段续接，不授予 BACK 权限。
- 复用原 WAIT_FOR_DETAIL_LOAD、连续稳定确认和详情 BACK 前复核，清除上一媒体的临时翻阅/稳定采样、保留原列表位置与事务，正常详情的既定阅读行为不变；媒体直接返回列表仍沿原列表位置验证；媒体仍未离开、其他页面、证据不足、遮挡、用户触摸不得据此补发 BACK。日志区分 mediaParent 续接与旧 lateContentArrival；不新增恢复状态、持久字段或导航入口。
- 本地下载前版完整源码导出 artifact 15871590865，校验基线 SHA、440 个生产文件字节长度/SHA-256，核验实际修改的四个生产 blob；与已编译的 core/business/gesture-api 依赖源逐字节比较，仅 Runtime 和 SocialBrowsePort 不同，重新编译这两份真实生产文件并运行 JVM 组件回放 PASS。覆盖有效父详情、非媒体来源、错误页面/包名、窗口不可用、低置信度、空/同源指纹、用户触摸、运行停止、原列表快照缺失、原媒体指纹缺失、错误阶段，以及原有阶段派发与两次列表位置匹配。模拟适配器切换阶段，不冒充 Android 实际 BACK 或完整生产 UI 闭环；现有 BrowseGoldenClosureTest 增加同类正负断言及保留原位置、无盲目第二次 BACK 的 Runtime 调度验证，保留全部旧断言。归属 G-BROWSE。
- 本版全量 CI PENDING；Android 适配器完整编译及真机视频实际返回目标/普通详情续接/原列表位置 NOT_RUN，未确认媒体与父详情的内容标识关联（沿用既有事务及页面指纹契约）。无新增或删除文件。
