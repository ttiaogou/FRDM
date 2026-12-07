# AUDIT_REGISTER — PP 持续审计台账

仅维护尚未核销的问题、候选、限制与待验事项；规则见[持续架构治理规范](ARCHITECTURE-GOVERNANCE-POLICY.md)。本表不授权施工。原始核查基线 `7000ed094517d7ae1236d836ecae0f34e2c1fdd2`；收敛前全部记录、历次修复证据及既有核销依据见[收敛前完整审计台账](https://github.com/ttiaogou/FRDM/blob/4dddea282444646bb7a6df8b59f0b0353488b690/docs/audits/AUDIT_REGISTER.md)（固定 SHA `4dddea282444646bb7a6df8b59f0b0353488b690`）。本轮去流水化前的完整记录见[固定提交原件](https://github.com/ttiaogou/FRDM/blob/3f6d03be42011755c23f07d506bca4d0a8aeaa3e/docs/audits/AUDIT_REGISTER.md)；日常任务按 AGENTS 豁免，不入账。复发沿用原编号；已核销事项见[核销索引](AUDIT_CLOSED_INDEX.md)。

状态：CANDIDATE 待证实；OPEN 待处理；RETAINED 已分类保留；LIMITATION 已知限制；DEFERRED 延期；IN_PROGRESS 处理中；VERIFY_PENDING 待验；REOPENED 复发；CLOSED 已核销并退出当前台账。旧事项的证据和状态原样保留，不因本次 CI 自动关闭。证据基线及完整历史叙述见上述固定版本。

## 遗留及文档事项

| ID | 分类/等级 | 证据与影响 | 状态 | 后续处置及关闭/复核依据 |
| --- | --- | --- | --- | --- |
| HTA-B-36 | OCR IPC/高 | 用户明确仅保留一套 IPC；删除旧宿主客户端、两份旧 AIDL、插件 JSON binder 与专属方法和旧 action；拒绝未知 action | VERIFY_PENDING | 现行 IOcrPlugin 及签名、既有模型选择数据、引擎释放与识别保护保留；旧 JSON IPC 停止支持；R5后B-36 CI 47758093271 四必需作业 SUCCESS（run汇总尚在更新），真机待验 |
| HTA-B-48 | OCR旧选择器/低 | 已无生产调用的双识别器策略 | VERIFY_PENDING | R5 按专项授权删除 selector 文件和专属2用例及过期证据映射；现行多语言 OCR、Token保护及历史字段不动；R5 CI 47754815612 SUCCESS，真机待验 |
| HTA-B-51 | 浮窗资源/低 | 六个无使用的旧drawable | VERIFY_PENDING | R5 按专项授权实际退役六资源；基线反查+21变更文件增量核验；当前菜单、历史冻结与负例保留；R5 CI 47754815612 SUCCESS，真机待验 |
| HTA-B-10 | 个人动态访问/高 | PersonalVisit / NearbyBrowseRuntime 同窗新代次 Activity 约束、动态返回旧 WindowRef 完全相等阻断 | VERIFY_PENDING | 本次施工 CI_PASS：[CI 47773438686](https://github.com/ttiaogou/FRDM/actions/runs/47773438686) SUCCESS（`4b900a29b015f0e85726492d92f4630d09742dfb`）；后续 [CI 47777104280](https://github.com/ttiaogou/FRDM/actions/runs/47777104280) SUCCESS（`419f6dcf59771e199bf446cb6e598deae7ab1b06`）。复用现有导航账本的精确动作关联；私聊/招呼/附近共用 PersonalDynamicVisit 单次导航证明，必须已完成、同包同窗、新代次、实际目标结构；中间资料页返回必须匹配原资料 Activity。旧动作、错命令/窗/代次、未知/未派发、触摸/冲突均不得继承新 Activity；原 lease、READY、安全派发及独立父页返回确认不变。组件正负例已通过，真实设备同窗不同 Activity 合法/错误转场及完整返回 NOT_RUN；只保留待验项，不重复施工、不整体核销 |
| HTA-B-11 | 资料返回/高 | X02 dialog.h 系统 BACK 与02/04冲突 | VERIFY_PENDING | 用户裁决禁止系统 BACK；平台及专用入口、枚举与旧授权退役；物理返回保持实时窗口/组件复验。dialog.h 缺已确认关闭控件，保留事务只读重检，不消耗派发次数；首轮 CI 47763895494 架构两项失败、动作/业务通过；本续批迁移遗留结构断言，待新 CI、真实关闭控件与设备返回证明，未核销 |
| HTA-B-18 | 弹窗处置/高 | 普通 READY 可能阻断局部安全关闭；ACTION_DISMISS 规则冲突 | VERIFY_PENDING | 用户批准独立安全处置；绑定精确待派发命令、当前窗口和真实关闭控件，完整安全扫描及统一物理手势/写权，普通 READY 不变；旧节点关闭及专属授权退役；首轮 CI 47765831046 动作/业务组通过、架构两项旧断言失败；已迁移回调与外部弹窗证据检测，CI_PENDING、真机待验 |
| HTA-B-29 | 页面身份/高 | 视频及招呼卡片入口剩余 Activity 依赖 | LIMITATION | 本次授权施工范围工程验收完成：[CI 47777104280](https://github.com/ttiaogou/FRDM/actions/runs/47777104280) SUCCESS，源码 `419f6dcf59771e199bf446cb6e598deae7ab1b06`，架构、动作安全/业务闭环、Freedom/OCR debug APK 均通过；CodeQL/Publish 按条件跳过。已完成媒体返回来源改用确认 BrowsePageKind、资料页真实结构复核及招呼读取前景卡片/列表识别，停止重复施工。首批视频放行因原负例失败已撤回，原视频指纹及卡片入口写入 Activity 保护保留；仅剩无匹配 Activity 视频身份和招呼卡片写入的独立真实结构/转场正反证据及必要真机复测（NOT_RUN）。当前仅保留限制，不将未完成能力计为 CLOSED |
| HTA-B-41 | 诊断生产者/高 | 现行文本推断与历史兼容同路径；剩余 String relay 与 legacy 消费者 | LIMITATION | 本次架构返工及已迁移范围 CI_PASS：[CI 47773438686](https://github.com/ttiaogou/FRDM/actions/runs/47773438686) SUCCESS（`4b900a29b015f0e85726492d92f4630d09742dfb`）；后续 [CI 47777104280](https://github.com/ttiaogou/FRDM/actions/runs/47777104280) SUCCESS（`419f6dcf59771e199bf446cb6e598deae7ab1b06`）。原两次 CI 的 3 项同源架构失败已通过 TargetAppReadiness.kt 私有 DiagnosticReason 精确准入及重复/额外组件阻断负例解决；原生产和检测算法不变。全局触摸、输入来源账本、模型传输、目标应用状态、AI 草稿周期及动态浏览44处周期事实已切 typed input，保留原 run/cycle/请求关联及实际异常级别。剩余 Momo/OCR/手势周期 String relay、其他 legacy 消费者未退役，历史 schema v1 保留；统一 ZIP 真机证据及真实事故连续计量 NOT_RUN。不再重复本次 CI 返工，不将整体事项计为 CLOSED |
| HTA-A-04 | 浏览返回恢复/高 | 未派发仍 300ms 轮询 | VERIFY_PENDING | R3 共用返回入口消费共享有界退避；保留 visit 和实际目的页核验；首轮 CI 47750545221 整体失败（B-34 生产者缺口），本项新增用例未报失败；最终 CI 47752739020 SUCCESS，真机待验 |
| HTA-B-34 | 浏览输入来源/高 | 动作、触摸描述及分类字符串参与控制 | VERIFY_PENDING | R3 迁移 typed kind、触摸事实及 ledger；未知/重叠安全复核；首轮 CI 47750545221 业务组 7 项失败，根因滚动 producer 未分类，已补齐原 classifier 接线；第二轮 CI 47751370947 因业务测试局部变量重名编译失败，已改名，第三轮 CI 47752739020 SUCCESS，真机待验 |
| HTA-B-01 | 正常访问与恢复/高 | 普通观察式详情接纳、读取、采集及返回重复 Android 恢复门禁 | VERIFY_PENDING | R2 普通访问消费现有租约与当前访问证据；真正恢复/招呼准入/特殊安全返回继续保留；CI 47746982627 SUCCESS、真机待验 |
| HTA-B-02 | 私聊搜索/高 | 搜索完整绑定及平台 viewport 强制 composer | VERIFY_PENDING | R2 既有隔离结构搜索与实际消息区窗口；无 composer 变体、错窗负例；标题缺失/无可靠联系人归属仍待证据；CI 47746982627 SUCCESS、真机待验 |
| HTA-B-21 | 身份采集/高 | 上游观察式详情准入阻断无 composer 的真实身份源窗 | VERIFY_PENDING | R2 允许准备态采集，真实 ID/返回与严格完整业务绑定分离；原发送门禁不动；CI 47746982627 SUCCESS、真机待验 |
| HTA-A-03 | 页面路由/高 | 原 UNKNOWN/NON_CHAT 推断可把只读父租约保持误作子页确认 | VERIFY_PENDING | R1 改为真实现有浏览 owner/visit 的正向证据；保留原 UNCLASSIFIED 和独立写权；R1 修复 CI 47745265124 SUCCESS；真机待验 |
| HTA-B-06 | 派发安全/高 | 原非空命令及搜索前缀不能证明实际 pending action | VERIFY_PENDING | R1 消费实际 pending ID、visit、窗口、租约及共同安全检查；原精确子事务和独立安全门禁保留；首轮 CI 47744739714 架构 1 项因旧回调定位失败，动作安全/业务通过；仅修 A05 检测定位，生产不改；修复 CI 47745265124 SUCCESS；真机待验 |
| R09G-G01 | 可达性/中 | showNodeMoreMenu 单引用；R09-B1 清理触发两项悬浮菜单契约失败，已回滚 | RETAINED | 另行授权真实可达性及 UI 契约审计；验证旧测试，不凭单引用删除 |
| R09G-G02 | 历史占位/低 | GesturePolicyPort.kt 无声明占位及六个 main、两个 test 失效排除路径；非活动实现 | RETAINED | 保留冻结配置/原测试；精确证明后独立授权处理，不宣称节省 APK |
| R09G-G03 | 相同方法体/低 | 七组 recycle、clear、getOrCreateKey、sha256、reset、bool/int、intersect；不同生命周期、存储、密钥域、APK、lane、类型或 S0 | RETAINED | 保留原分类，若有新证据才复审语义；不强行合并 |
| R09G-G04 | 接口/中 | PDC-G 基线 `35207585e3ab4c9f638be97ebb0e74ed1fad970f`：ChatPagePort 实有 47 个声明；全仓检索仅 `isReceivedGreetingsListActivity`、`canSafelyNavigateBackToSessionList` 各有接口及 Adapter 定义、无调用者；身份状态方法仅供 Adapter 内部样本投影使用。其余端口具有生产/测试调用或默认兼容语义；ChatMessagePort 三个发送确认重载仍承载调用、新鲜度及 fixture 契约 | RETAINED | PDC-G 在同一端口内移除两个无消费者的平台判断；样本状态读取改为 Adapter 私有 helper。其余接口与重载保留；若未来考虑兼容退役，需先证明外部消费者切流并独立授权 |
| R09G-G05 | 结构风险/中 | 当前边界检查列出 16 个大文件 advisory（历史初筛为 11）；文件长度本身不是职责越界或冗余证据，本轮未取得逐项状态/调用链证据 | DEFERRED | 仅在有具体职责、状态或调用链证据时恢复审计；不按行数拆分，不阻断已独立完成的 PDC 阶段 |
| R09G-G06 | 缓存与异步/高 | PSC-G 在既有 `DraftHistoryPreload` owner 内把一次性历史槽绑定已验证 contactId、visit token、run generation、任务及 windowSessionKey；错配不复用，清槽并按当前验证身份重新查询。旧 OCR 迟到结果仍由 Runtime visit/run/任务/页面门禁及 coordinator 请求代次拒绝。PSC-G 全模块 CI [47499702299](https://github.com/ttiaogou/FRDM/actions/runs/47499702299) SUCCESS，含新跨上下文负例及三条适用回归 | DEFERRED | 代码路径与自动化验收完成；同设备 OCR/caller 时延分位仍待 AIOBS-012 同条件采样。不得据此改变 OCR 节律或安全门禁 |
| R09G-G07 | APK 体积/中 | R09-G 普通 5595612 / 精简 5593806 bytes，差 1806 bytes；DEX 变化不等于 APK 变化 | OPEN | 独立打包分析，记录实际 APK 内各项大小；不得用外层 ZIP 比较 |
| R09G-G08 | 签名与隐私/高 | debug 签名只保证同 run 配套；debug 日志可能含聊天正文 | LIMITATION | 使用授权会话、脱敏日志；正式签名/隐私专项另行授权，勿视 debug 为正式发布 |
| R09G-G09 | 真机/高 | F01–F12 均 DEFERRED/NOT_RUN；用户独立验收 | DEFERRED | 按 R09-F 原场景记录设备、版本、配套 APK、行为和脱敏证据；通过后才关闭 |
| DB-BROWSE-DEVICE | 动态浏览真机/高 | 基线 `334345fb05da2052f367ff2a78ec21afbf4300c0` 复核四项缺口，原 Runtime 内返工及 B03 原主入口保护已纳入同一提交；新 CI PENDING。真实 Android 在展开评论时的单次 Back 目的地、不同布局中可靠视口、窗口代次变化后合法续接及用户接管仍未实测 | VERIFY_PENDING | 使用最终同 SHA 候选 APK，覆盖普通动态、部分节点采集恢复、低热单双图、高热与迟到热度及迟到请求、视频、遮挡/窗口代次变化/原列表位置，导出现有脱敏统一诊断 ZIP |
| NB-DEVICE-001 | 附近真机/高 | OWN-33；最终生产 SHA 2a961467451bef2a983530356c17adb006237a04，CI 47617704108 SUCCESS。新增真机证据 run 1796538666277-8edebf00：动态3跳过→组件返回→附近列表闭环；55/3922/33进入动态并共33次滑动完成；筛选、命令关联及部分同触发截图/节点树有效。B03/CANDIDATE，部分正常行为实证，完整设备验收未通过；18项隔离单点退化最终均被拦截，2项原断言缺口在既有黄金用例补强，CI_PENDING。 | VERIFY_PENDING | 新增事故不返回故障-742（2026-12-06，固定源码 e520d120e3632ddcebc65efe9f700002fd1976ee）：seq328–329 中间 dialog.h window792 关联、seq349 真实 window791/activity 空拒绝 CHILD_OWNERSHIP_NOT_CONFIRMED、seq350–352 UNCLASSIFIED；incident-352 有现场截图及节点树。安装 SHA 未确认；ST-G11 纳入 [STG 施工文档](../tasks/active/FRDM-STG-subtransaction-governance.md#44-附近资料页无数字且不返回st-g11复用现有-nb-device-001)，修复原导航归属衔接，保留最终授权；动态无数字/未知按原规则直接返回，不是故障根因。STG-B2 已在原导航票据、NearbyBrowseRuntime 与精确命令 readiness 路径实施；seq333/338/341 NULL 包名事件不放行，仅消费原目标包内容事件/新鲜结构并保留独立安全检查。B2 CI [47634370840](https://github.com/ttiaogou/FRDM/actions/runs/47634370840) SUCCESS；STG-D 原个人动态能力迁移至 PersonalDynamicVisit，附近已切流，原阈值/抽样/真实结果与统一授权不变；D CI、退化及真机待验；未核销。仍有附近误入视频速聊房间（1150/1158），无确认退出组件；动态到底/自动返回未证实，用户单独优化；故障节点/截图仍有缺失，不能宣称100%覆盖。原真机包未提供可核验安装SHA；公共动态误点不在本专项。本次仅正常行为防退化，生产不改。 |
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
| D01-009 | 兼容/高 | D01-C：组合范围保留旧关联诊断报告兼容；未关联历史仍要求 diagnostic_manifest，active/finalizing 排除和删除保护不变 | VERIFY_PENDING | 第二批 CI 47293884620 SUCCESS；UO-F 现行带哈希封存清单及 AI 清单在 copy/receipt 前验证，历史无哈希清单显式标记；源损坏拒绝签发 receipt，取消/失败保留原数据。新 CI/真机 SAF 待验 |
| D01-010 | 遗留/中 | D01-D1：同一基线分批扫描 App 239 个 main 源码及资源，createBatchArchive 仅见定义；旧两项单测已迁移到唯一 createExportBundle，生产仅删旧方法 61 行 | VERIFY_PENDING | 新提交全模块引用检测、单元测试及完整 CI；不宣称动态可达性穷尽 |
| D01-011 | 交互/中 | D01-F：综合导出唯一入口保留隐私提示、确认、活动采集封存选择、取消及失败保留、回读校验后清理；移除旧归档选择专属提示 | VERIFY_PENDING | 新 CI；真机导出、取消及失败验证 |
| D01-012 | 导出/中 | 原节点 ZIP 默认优先手动缓存而非时间最新；相关方法已移除，CI 46142186044 success | VERIFY_PENDING | 随 D01-001 真机验收 |
| D01-013 | 生命周期/中 | PSC-G 保留 attach 失败后的 fresh detached snapshot 供只读层级查看；捕获仅纳入当前目标包，服务在目标变更、窗口切换、显式清除、中断及销毁时同时清理层级/边界浮层与 use-case 缓存；导出仍剥离 EPHEMERAL 文本。既有 app 用例补 attach 失败保留/清除正例，架构测试核验服务失效路径 | RETAINED | 真机临时文本内存生命周期 NOT_RUN；不把 detached snapshot 用作操作或授权证据 |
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
| AIOBS-001 | 观察/中 | `PageObservationCoordinator` 仅合并事件触发；回调由各业务 owner 执行新鲜只读读取。监控 preview 是独立目的及通道，没有证据证明可共享同一不可变快照。PSC-F 保留分离读取，实际跨通道 snapshot 次数和 caller 成本未测 | DEFERRED | 仅在设备或同条件测量证明同包/窗口/代次/时点/读取范围兼容且读取确有重复后，才评估原 owner 内共享；不得复用旧快照授权 |
| AIOBS-002 | 样本 I/O/高 | MomoChatSampleNodeTreeStore.record 同 snapshot 三种格式 dump/文件写入；调用栈从页面读取；主线程负担未实测 | CANDIDATE | D01-E 测线程及性能/消费者，禁止直接删格式 |
| AIOBS-003 | 缓冲/中 | PSC-F 复核原 recent deque（512 条）、有界 FIFO writer/lane reserve、独立 rolling lane 和 incident evidence owner；已有队列隔离/关键证据及 100 次重复场景夹具。未测 Android heap、真实 P95/P99 或跨根总盘；不再建第二 ring | VERIFY_PENDING | 复用现有正负测试；真实设备压力仍待验，有限缓存策略维持原 owner |
| AIOBS-004 | 关联/高 | run/task/trace/action 已有；跨通道 observation/capture/parent 实际覆盖未穷尽 | CANDIDATE | D01-B/C typed contract 与生产者/消费者映射；UO-A/B 原 run 绑定 AI transport legacy、OCR 原 request 归属及无源 relay requestId；其余关键生产者/跨代直接等效仍待验；证据留存阶段三基线 d207504c2a624c2c9d31a105056b8499001f2871：现有 READY/退出、私聊交替和动态浏览权威分支提交 typed BUSINESS_CYCLE_BOUNDARY；诊断入口按原 run/任务/代次关联阶段与闭环，保留原 JSONL v2 字段及各事务 trace；边界确认不等同正常留存准入，迟到/缺失/未确认和历史 legacy 不推断归属。首轮 CI 47308184966 动作安全及业务组通过，A09 接线测试通过，但 A02 原 PageRuntimeSessionState 引用上限 19 被新增 helper 超出（20），架构组失败；修复仅收敛 helper 为必要事实参数，原门禁不变，修复 CI 47309863880 SUCCESS；阶段四先在现有 FIFO/normal spool 实现明确闭环边界行的独立最新槽、原子发布与累计计数，缺失/延期/恢复/错代/队列丢失/写失败不准替换，未归属普通日志保留原字节滚动；仅边界证据覆盖，不宣称完整过程记录覆盖。完整生产者逐事件归属、普通日志闭环留存及跨通道故障冻结仍未完成，设备 NOT_RUN；边界滚动 CI 47313261231 SUCCESS。ER4-A/B 在原诊断入口增加来源捕获，复用 v2 parentEventId 指向原闭环起点；读消息/OCR、模型与原始发送事务、浏览阶段、观察计划及手势命令按发起时来源携带；原事务 ID/局部代次保留，跨 run 拒绝，缺失起点/已有父链/历史发送不借用后续闭环。B05 增加来源迟到、跨代/跨任务/跨 run、原 ID 及 codec 保护，A07 唯一网关调用强化。部分 legacy、OCR 逐行/全局 relay、独立历史恢复及样本仍未穷尽，不宣称完整过程覆盖。ER4-C/D、设备验收待办；ER4-A/B CI 47355169306 FAILURE（A02 仍要求旧 Gateway 调用，290 项中 1 项失败，动作安全及业务通过，APK 跳过）。修复仅同步 A02 活边界至 createGatewayForOrigin(configuration, cycleOrigin).decide( 及默认注入工厂，原负向用例独立检测断开两处边界；生产代码与原 A07 不变，修复 CI 47359120219 SUCCESS。ER4-C 本批在原 OCR 批次 sink 补逐行/裁剪/隔离日志来源；原 writer 对普通记录基于实际写入起点及直接父链进行保守准入分类，未证实、异常和独立证据不进正常候选，原落盘与滚动不变。B05 覆盖未写入起点、迟到、跨 run/任务、局部代次、保护和槽内容；第一批 CI 47364182805 SUCCESS。ER4-C 剩余处置：原 OCR relay 绑定有界原 requestId 来源，无源/独立测试不借用活动 run；writer 验证仍在盘的同子任务有界间接父链，缺失继续原兜底，历史恢复和源附件/样本引用不纳入普通候选；独立样本、核验、OCR、AI 上下文保留原存储边界，跨通道冻结与资源预算分别在第五及第七阶段处理。未穷尽其余 legacy，明确保守处置，不宣称全部归属。B05/B07 原文件保护，ER4-C CI 47368331568 SUCCESS。ER4-D 原候选一次写入已验证过程，明确正常成功终态保留原入队关键优先级、仅无故障且可靠归属方可入候选；未决 typed MODEL/SEND、异常、缺失、超限、写失败不替换旧槽。发布/替换累计区分边界/过程行及字节，旧报告 null，AI 投影不冒充完整生产者覆盖。B05 两主任务各100轮及原保护延续；未证实 legacy、独立附件/样本/历史仍原留存；第五阶段完整故障冻结和 CAP 统一预算待施工。ER4-D CI 47371086854 SUCCESS。ER5-A：原 incident 准入后且正常滚动前读取候选/最近槽已在盘原始父链，按 run/主任务/起点与有界间接证明关联；原 BEFORE 时间线预算内冻结起点与代表过程，明确 SAME_BUSINESS_CYCLE 不等同精确事务；capture.json 记录缺失/部分/冻结量，原截图/节点、历史及导出路径不变。B05 新增超出短时间窗、跨 run/任务拒绝、普通淘汰后 incident 独立保留。ER5-A CI 47373288096 SUCCESS。ER5-B：原 AFTER 预算内持续冻结同已落盘起点/同子任务已冻结父链及精确恢复事务，短窗结束后只接受可靠关联，原 end 状态保留并更新行数/超限标记；取消全局旧 incident veto，按当前候选起点判断；原实际故障/恢复保护与截图采集不变，节点状态及 AI 投影区分恢复后与触发现场附件，精确终态复核后方可声明恢复后节点。B05 原文件新增超窗、错误来源、原终态、新闭环隔离；无法验证来源及独立附件跨通道仍有缺口，设备 NOT_RUN。ER5-B CI 47375242349 FAILURE（A09 290 项中 1 failure、1 error：input.toEvent 唯一转换与顺序原检测无法识别改名；业务及动作安全通过，APK/CodeQL 跳过）。修复仅在原转换前补充恢复来源，原 input.toEvent 入口与检测不变；修复 CI 47377322353 SUCCESS。ER5-C 原 writer 发布首个同 run/主任务/权威 stage/generation 新完整闭环后，原 incident latest_evidence.json 在原24KiB上限内一次冻结其全部边界及代表过程，保留精确恢复终态；错代、切换、丢队列、抢占、发布失败与未完成不冒充首个有效续接。AI 导出复核精确原起点、终态、序列、代次和边界；原历史及清单路径不变。B05 AI/浏览、队列丢失、切换、首次发布失败、部分冻结及导出正负保护；预算/无源/原恢复边界/独立附件与真机压力验证缺口如实保留，ER5-C CI 47380414517 SUCCESS。ER6-A 同事务显式父根冲突隔离，歧义无源终态不结算；8个有界原因/窗口/阶段/异常元数据变体分别统计，首个保护、超限次数明确，latest_evidence 原24KiB内保留最近触发及终态，AI 导出核验关联及累计一致性；B05 重复100轮及冲突/变体/终态保护。ER6-A CI 47382452203 SUCCESS；第一批 ER6-B/ER4-5 留存补齐：原 FIFO 在确认同事务/内容及持久化成功后省略重复主日志详情，保留变化、终态与首次续接；最近截图/节点以内容摘要复用首次及有界变化槽，原预算、清单及历史路径不变，失败/忙/超限显式缺失；AI 上下文绑定原 run/task/cycle/request，导出哈希引用及历史按引用保留，OCR 既有精确关联保留，样本仅 run 配对/来源回调而非确证附件；正常闭环发布累计已准入发送观察、交接/图片验证及耗时，不代替业务计数权威。B05 增加重复现场及变体、内容损坏、跨通道历史回归，既有正常轮转测试补统计断言。CI PENDING，设备 NOT_RUN；未核验真实样本、全生产者及长时压力；CAP-A-D 与 CAP-E/ER8 留后两批。 |
| AIOBS-005 | 现场/高 | captureAnomalyPage 异常触发后重取窗口快照；尚缺明确 PRE/AT/POST 和 captureDelay 语义 | OPEN | D01-C、D02-B/C 标注证据时效和窗口代次；UO-D 现有取证 worker 复用精确序号节点入口，typed 完整页面上下文不受 category 限制；OCR 源截图明确拒绝原因，provider 完成时刻与写盘时刻分离，不冒称平台采集时刻。第二批 CI 47293884620 SUCCESS；UO-F 非 OCR 节点在投影时复核原任务/窗口/序号/时效，真机与新 CI 待验 |
| AIOBS-006 | 背压/高 | PSC-F 源码与既有测试确认 writer lane/reserve、seal slot、`incidentQueueRejected` 及 capture rejected/missing reason；`lateUnknownFaultRetainsIncidentAndNodeReserveAfterEarlyContextWarnings`、`queueReservesKeepNormalAndWarningPressureOutOfCriticalAndSealCapacity` 覆盖合成队列压力。真机吞吐和所有生产者饱和路径未实测 | VERIFY_PENDING | 保留有界队列/拒绝计数与缺失分类；设备压力及完整生产者覆盖待验，不加同步写盘兜底 |
| AIOBS-007 | 总预算/高 | 日志、样本、图片、保留异常各自配额；跨所有根目录的总盘上限需核验 | DEFERRED | D03-A 整体磁盘容量与长期压力测试；UO-F 资源指标缺失字段不当作 0，明确 NOT_COLLECTED，独立历史相同内容比较改用已有流式 SHA-256，实测未执行；阶段四两主任务最新边界槽与当前候选分别受原 normalLimit/4 子预算约束，合计仍纳入原 normalLimit，未归属日志保留兜底，计数区分边界替换与原普通淘汰；非全局预算定标或长期实测 ；第二批 CAP-A–D：原诊断 writer 增加 resource_usage.json 分项逻辑字节、文件数、已知缓冲、5m/1h/5h/24h 检查点及封存峰值计量，纳入原清单/导出；未测堆、队列载荷等不置零。原诊断及独立故障保留按价值优先级、活动保护及有界淘汰汇总执行；临时归档/导出预检物理空间，清理可识别废弃副本而不删原证据。既有分项预算不变；真实长期样本尚缺，CAP-B 全局数值及统一总量写入准入未定标，会话图片/索引及完整堆占用仍无全局上限；CAP-C/D 部分施工，设备 NOT_RUN，第二批 CI SUCCESS。第三批 CAP-E/ER8：继承第二批 fd799408 / CI 47392452242 SUCCESS（架构、业务与双 APK 构建；CodeQL/发布跳过），既有 B05 两主任务各100轮、100次重复故障、事务隔离、首次恢复保护、轮转与历史淘汰、进程恢复、导出回读证据不重复建设。集中补可用空间为零时拒绝封存、原分段不丢失及恢复后封存；可选目录扫描遇写入器压力或原2秒计数周期时间片主动停止并明确 PARTIAL；资源检查点跨 run、损坏、部分/异常恢复状态与统一导出哈希完整性纳入原 B05。CI 47393837565 SUCCESS。真机 5m/1h/5h/24h NOT_RUN，CAP-B 数值、总量准入、未限定样本/堆及全局压力验收仍 OPEN，不得核销 AIOBS-007 或宣称最终验收完成。 |
| AIOBS-008 | legacy 分级/中 | toEvent 依赖旧文本推断；用户历史 R11-002 的部分 INFO/WARN 误判已修，**不是新故障** | CANDIDATE | D01-B typed 来源迁移并复核 R11-002，不重复立项 bug；UO-B 异常双提交改为一次 typed+展示投影，legacy 兼容仍保留，第一批 CI 47289301858 SUCCESS；剩余必要 legacy 生产者逐项处置仍未穷尽 |
| AIOBS-009 | 进程中断/中 | 恢复前次运行已有；未落盘的 recent ring 在异常强杀时可丢失 | CANDIDATE | D03-B 检查点与恢复完整性；UO-E 封存清理 pending 引用并写明缺失状态，前次进程退出缺节点状态显式记录，不重取现场。第二批 CI 47293884620 SUCCESS；UO-F 原子发布诊断清单。强杀/重连实际证据待验 |
| AIOBS-010 | 隐私/高 | 结构化节点不含文本、日志已规则脱敏；OCR/原截图/样本/导出敏感数据边界未穷尽 | CANDIDATE | D03-D 数据分类与导出安全；UO-B 展示在截断前复用原脱敏规则，异常展示不再复制 Throwable.message；原始截图、模型/样本及完整隐私验证未核销 |
| AIOBS-011 | 读取目的/中 | PSC-F/G 复核监控 preview 和业务读取目的不同；快照不跨通道共享。G 的单槽历史缓存只在同联系人、visit、run、task、window 全匹配时复用，不用于页面操作授权 | RETAINED | 不复用观察快照；真实跨通道成本仍待 AIOBS-001/012 的同条件设备测量 |
| AIOBS-012 | 诊断开销/中 | caller 执行字段边界、事件分类和队列 admission；落盘使用原有 writer，caller 耗时分位未有真实样本。PSC-F 未改变调用路径；本地设备与 Gradle benchmark 均不可用 | DEFERRED | 需同设备/同负载 P50/P95/P99 及主线程样本再评估；不得以 CI wall-clock 代替 |

## BGP-02 冻结与施工文档复核（2026-11-29）

| ID | 类型 | 证据与影响 | 状态 | 后续动作 |
| --- | --- | --- | --- | --- |
| FRZ-001 | 冻结/高 | BGP-04 将全部已审计历史字节/逆向测试移出正常发现与阻断链，取消历史工作树门禁，保留业务、安全及架构检测 | VERIFY_PENDING | 核验本次 CI 与业务报告；实际设备验收不足单列，不恢复机械冻结 |
| FRZ-002 | 文档/中 | BGP-04 替换前序冻结解释，历史记录及原件完整性不设施工阻断 | VERIFY_PENDING | 核验现行施工入口及 CI |

## BGP-04 业务能力保护复审（2026-11-29）

| ID | 类型 | 证据与影响 | 状态 | 后续动作 |
| --- | --- | --- | --- | --- |
| BGP-AUD-001 | 业务覆盖/高 | 历史固定来源 `19ab9864023fe459537868f44668da3e59ae2f8e`，2651项身份；原最终分类工作副本未恢复，历史185/2251/191/24汇总不伪造逐项状态。最终固定基线 `d3ad0f2c131e7d518aa5e5ba7066f19d05bff4c0` [CI 47160969105](https://github.com/ttiaogou/FRDM/actions/runs/47160969105)：286 Python、2406 Kotlin全通过，三黄金入口、13组业务证据、25项手势、两debug APK通过，CodeQL/固定签名/发布条件跳过，真机NOT_RUN。施工六三处招呼导航修正已验；10个取消独立执行入口承接目标全部PASS（4个runtime原方法仍在黄金入口执行）；补回7条历史映射后2648/2651关联现行执行身份，3条仍缺完整目标。历史身份关联不等于全部语义等效。 | OPEN | 原始2651项及旧证据保留于[固定施工六记录](https://github.com/ttiaogou/FRDM/blob/d3ad0f2c131e7d518aa5e5ba7066f19d05bff4c0/docs/audits/AUDIT_REGISTER.md)与其指向的Library三份补充台账。最终增量 `phase7_historical_delta.tsv` SHA-256 `a8cb45734421b204b3075c576b269cb250ace8785e92bc68ae698bed5afd9fcc`，复验包 `PP-DEV-phase7-final-verification.zip` SHA-256 `d518bebb135d1ea26ad24d2289235fd693d11295ce195062b14fbf934c650f89`（交付附件，不新增仓库测试框架）。新关联：原顶层观察路由→VerifiedTopLevelRouteBoundaryTest同名方法；原整数编辑→ConfigurationEditorInputBoundaryTest同名方法；eventBurstDoesNotCreateAQuietPeriodTaskGate、unknownInteractionDoesNotStartManualHandoffEscalation→threeUnknownClicksDoNotTriggerTaskProtection；unknownPageEventsDoNotChangeTheCurrentTaskLease→unknownStartupPageEventsDoNotCreateLegacyHold；bothDirectionsProduceBoundedContinuousCubicGeometry→bothDirectionsStayBoundedAndMeetMinimumDistance；invalidConfigurationIsRejectedAndSeededGeometryIsRepeatable→invalidConfigurationIsRejectedWithoutFallbackGeometry及seededHorizontalGeometryIsRepeatable。3条剩余VisibleDraftFlowTest：runtimeResetAfterFirstRetryCancelsSecondRetryWithoutAStaleDraft、secondEmptyRetryCancelsIfUserEditsComposer（已批准单次重试，历史第二次排程不可达；现行唯一排程取消保护通过，原时点/完整断言未核销）；technicalModelFailureEmitsOnlyUnsentFailureAndDefersAfterTwoAttempts（原repository夹具preSendFailures及完整契约未证实等效）。保留[24项冲突](PP-DEV-PHASE4-CONTRACT-CONFLICTS.md)原21项局部核销、C11直接Android回调、C21混合及技术终态裁决、C22原证据丢失独立OPEN。OCR跨版本接线REVIEW；5.3 F02第四份/初始化第61组、原17组/202处精确对账与未证明的5.4候选保留原边界，不恢复重复盘点。最终性能Python103.090→27.477秒、Gradle157→70秒，实际测试6进程、缓存64/100，原有工程门禁通过。6种隔离生产组件退化（9个探针失败且恢复通过）及13项报告门禁退化均阻断；完整现行Runtime变异未运行、真机NOT_RUN，维护工时未量化；不关闭BGP-AUD-001或将验证结果扩大到未证明的全部契约。 AS-A~G有限断言治理结项（非全仓断言等效证明）：A移除伪造串联轨迹，补真实浏览工作流组件；B限定首帧断言退役及UUID关联修复；C 24处日志驱动条件替换，45处runUntilLog、95处反射明确保留；D 5份架构测试加强检测，286方法不变；E明确处置、不再扩充；F本轮13/13；G撤除临时工作流并归并台账，正式CI及生产/测试源码与已验快照一致。三黄金入口/13组能力保持，6份Kotlin测试、5份Python测试、1份证据映射、1份生产诊断UUID修复、2份治理文档净变更。历史有限证据及保留理由见[AS-A至E完整处置及历史证据](https://github.com/ttiaogou/FRDM/blob/be62d0054b67433ec4c81b1751ceb96c89d6bee9/docs/audits/AUDIT_REGISTER.md)。 专项执行SHA `963e7c9e2386d3cd1074caef9f82c759c3fcb26a`，[AS-F 47204722741](https://github.com/ttiaogou/FRDM/actions/runs/47204722741) SUCCESS，Browse 2/2、Runtime 3/3、Static 8/8均KILLED_ASSERTION；共同基线与恢复分别1/6/7项PASS，全部tracked_clean=True；F-D06/D08合法格式正例PASS。F-B01/B02各实际计数0→1断言失败；F-C01私聊quota前置负向断言1171失败，F-C02黄金招呼首次样本错误交还租约的直接断言及另一个日志等待断言失败，F-C03实际提交等待条件失败（9步），不宣称均为直接最终业务断言。F-D01~08各1个Python目标断言失败，非Kotlin编译或运行证明。证据artifact：browse [15774271164](https://github.com/ttiaogou/FRDM/actions/runs/47204722741/artifacts/15774271164) SHA-256 `2181b73819cbc7f04f7ac37add3037652077ae01f2353b3a1ad347e5642f1211`；runtime [15772044837](https://github.com/ttiaogou/FRDM/actions/runs/47204722741/artifacts/15772044837) `b22067d30f46263a486608cb1a750af6860aecb7be32271e387201257629e283`；static [15772469181](https://github.com/ttiaogou/FRDM/actions/runs/47204722741/artifacts/15772469181) `4d0c04eae356f58182e08f0d0c4322ca325fb6ca3c7ff9114f01b1a2fc613935`（Actions元数据digest及原始job日志核对，未下载独立重算，2026-12-17到期；固定执行SHA保留脚本与矩阵）。[正常CI 47204723280](https://github.com/ttiaogou/FRDM/actions/runs/47204723280) SUCCESS，286 Python/27.210s、Gradle 28s、287当前XML报告/13组业务证据、两debug APK；CodeQL及发布按原条件跳过。时间受缓存/运行器影响，不宣称断言治理带来加速。首次临时YAML启动失败无job，修复后仅一轮实际专项；历史EQ01/EQ02/LOG01及未受影响M系证据继承。 BGP-AUD-001仍OPEN仅承接既有未证实边界：2651项中2648历史身份关联、3条VisibleDraftFlowTest完整旧契约未核销，原分类工作副本缺失及C11/C21/C22等原冲突/OCR跨版本接线继续跟踪；私聊/招呼未证明同一完整模型-Adapter事务，浏览从已验证滚动边界开始且未实际打开第二卡片；设备NOT_RUN，不晋级PROTECTED、不宣称正式发布或全量等效。有限断言专项不再重开或重复验证，未来仅依据真实新增故障/变更维护。 |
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
| OBS-CLOSURE-002 | 导出关联/中 | incident-123 latest_evidence seq148 为精确终态；单 incident 导出原来只从 timeline 收集序号，窗口后终态可能遗漏。原导出使用 occurrences 而非 consecutiveFailures 分类；未关联的 15 条不是业务恢复失败证明。 | VERIFY_PENDING | 复用 transactionKey/outcome 验证终态身份、序号、状态；导出明确证据路径/序号/状态，选定 incident 引入可证终态引用且仍遵循时间/任务筛选；分类用连续失败数，资源指标显式报告原有缺口。UO-C 基线 64b63753ec72fcf053e6506ca0d289c165a57da5 发现首触发与最新 streak 混算；writer 持久化 current/peak 分类及序号，导出消费封存分类、旧目录仅标记初始分类并区分 streak 来源。第一/二批 CI 47289301858、47293884620 SUCCESS；UO-F 源事件缺失与决策丢失标 INDEX_PARTIAL，OCR callback 必须原 run/task，非 OCR 节点复核完整原触发；新 CI/真机及完整覆盖仍待验。缺失或错代次不推定恢复，旧存储状态原样展示。 |
| OBS-CLOSURE-003 | 观测入口/高 | 基线 `64b63753ec72fcf053e6506ca0d289c165a57da5`，MonitorStoreRepository.recordException 先 addLog（legacy）再 manager.recordException（typed），重复生产且展示 raw error.message；MonitorStore 展示只截断。 | VERIFY_PENDING | UO-B 一次 typed+display-only、展示先脱敏；原 typed ERROR/详情/legacy 兼容保留。现有 test_observability.py 新入口约束通过第一批 CI 47289301858；真实计数/设备和完整隐私另验。 |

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
| BP-001/002 | OWN-24；严格解析、全量迁移、原子替换和 UNKNOWN 保护保留。PSC-B 新增段队列单快照批量提交、compare/write/readback 与精确幂等重试不重写；100/1,000/10,000 合成段集按加解密调用和文件长度验证，回复账本持久化测试 28 项 PASS、全 business 测试 1048 项 PASS。PSC-B CI 尚待；Android Keystore、设备文件系统及断电验证未执行；历史账本无安全淘汰合同，容量绝对有界 DEFERRED | VERIFY_PENDING |
| BP-003 / AIOBS-010 | 整任务和分段账本独立密钥域及 AES-GCM 加密，原字段/文件名、发送去重语义保留；PSC-B JVM 回复账本持久化测试 28 项 PASS。PSC-E 源码复核：模型配置解密/格式错误抛失败且保留原密文；conversation store 使用 Android Keystore AES-GCM，缺 key 解密 fail-closed；样本及 OCR 复核数据落在 app-specific owner，普通日志仍脱敏。PSC-E 完整 CI 47496541419 SUCCESS；Android 密钥丢失/轮换、升级降级与设备文件系统 NOT_RUN | VERIFY_PENDING |
| BP-004/009 / R09G-G06 | 主机/插件共享尺寸字节限额、FD 有界读写、串行解码、标注及图像传输所有权保护；CI 46740518728 架构门禁、主程序/插件构建及 OcrProtectionTest 5/5 通过。Android FD/解码、原生资源释放及实际性能未验；5项 JVM 测试不冒充平台输入行为证明 | VERIFY_PENDING |
| BP-005 | Host 发现/绑定/回调/唤醒/复用及 Installer 发布前签名校验已实现；PSC-E 复核 `OcrPluginHost` 对组件权限、包版本、host/plugin 签名及 Binder 后签名；插件 exported service 由 signature 级 BIND_OCR_PLUGIN 保护，协议及两侧 AIDL 未改。父提交 CI 46740518728 两 APK 签名检查和 OcrProtectionTest 5/5 PASS；PSC-E 完整 CI 47496541419 SUCCESS。设备安装/绑定正负向及签名轮换 NOT_RUN | VERIFY_PENDING |
| BP-006/012 / AIOBS-004/005 | 5秒触发准入、窗口代次复核、截图缺失/写入失败/封存迟到原因已实现；CI 46740518728 R11 与 RunDiagnosticsStabilityTest 5/5 通过，截图忙碌、完成、封存后迟到及拒绝已具组件证据。故障现场实际匹配及平台回调时效未验 | VERIFY_PENDING |
| BP-007/010/011 / AIOBS-002/006 | PSC-A（`45e9ffff136f87682e6aab1c48026e7bb302b012`，CI 47486887263 SUCCESS）：启动 SharedPreferences 耐久提交失败不开放派发；stop 提交失败关闭本进程门、继续撤权/清理并返回非耐久。同步 stop 保留，完全异步化 DEFERRED；后续本专项修复：同一 MonitorStore 内先写入仅否决的停止记录再提交原授权，进程重启复核停止记录；原 commit 失败但记录存在时旧 true 不再恢复。两条持久化路径同时失败仍无法区分主动停止与正常异常退出，风险保留；本次 CI/设备验证待完成。PSC-B：`1d9a31a24362fed8dfb4c14d4c69548a63f14d1d` + fixture correction `174b53d08529a7dd6405909e374d9afb67b40861`，CI 47492514010 SUCCESS；同步最终发送确认保留，账本绝对容量/安全淘汰 DEFERRED。PSC-C `82fce686c07c132bacfc88bce242584bd1bceb35` / CI 47493549710 SUCCESS：marker 原子替换真实返回、恢复分类明确且失败保留原件。PSC-D `12605f29b4edf2bfe4f345073c8696416f36195f` / CI 47495173065 SUCCESS：调度拒绝显式传播，现有 owner 清理并沿原生命周期重注册。设备线程成本、双持久化路径同时失败及实际设备进程重启验证仍未完成；BP-010 容量实测未完成；BP-011 原 writer 证据不替代样本 archive 验收 | VERIFY_PENDING |
| BP-008 / AIOBS-007/010 | `OcrReviewStore` 256 MiB/8192节点准入、无符号链接遍历、原子更新；超限拒绝且旧证据保留，失败新建条目仅清理本次目录。父 CI 46740518728 有 OcrProtectionTest 组件证据；PSC-E 源码复核无缺口。PSC-E 完整 CI 47496541419 SUCCESS；本地模块任务因 Android plugin 无法解析及无 SDK 未执行。设备外部存储原子移动、历史超限及吞吐/保留周期仍 NOT_RUN，不自动删除旧样本 | VERIFY_PENDING |
| BP-013 / R10-003 | 节点采集缺失原因与精确触发序列关联，封存 node_tree_status.json，AI 导出区分有效关联与缺失；CI 46740518728 RunDiagnosticsStabilityTest 5/5（含缺失状态）与架构门禁通过。真实窗口/节点权限及各种故障路径完整性未验 | VERIFY_PENDING |

## 独立未结事项与待核证据

| ID | 证据与剩余事项 | 状态 | 下一步 |
| --- | --- | --- | --- |
| M01-E2 | 详情头像不可见时身份前只读搜索及恢复准入已有专项回归，历史检查点未登记设备验收 | VERIFY_PENDING | 对照历史检查点 M01-E2，核查实际设备搜索、头像及身份采集续接 |
| L09 | 招呼入口方向连续性修复，弱观察不抹除最近确认侧；原记录未完成设备复核 | VERIFY_PENDING | 核查实际方向、边界及点击门禁；关联 L09-B |
| L09-B | 原入口点击 REJECTED 后旧导航被接管；已实施新鲜目标复核及恢复，底层拒绝原因未唯一确认 | VERIFY_PENDING | 核对真机入口点击、代次及续接；历史台账原 L09-B 补证 |
| FULL-08 | 原台账保留发送成功证据边界为独立任务 | OPEN | 审计发送确认、收据及计数；不以本轮测试迁移证明覆盖 |
| FULL-09 | 原台账保留生产完整链路组合回归为独立任务 | CANDIDATE | 对照现行三黄金闭环的实际生产路径及覆盖，确认剩余缺口 |
| GOV-TEST-A08 | PSC-E 按固定范围完成数据/网络/插件/导出源码复核：AI transport HTTPS/禁重定向/有界响应/安全错误字段，插件签名权限与宿主签名复核，app-specific 样本与 OCR 复核目录，综合导出读回校验；未发现需要新增独立检测文件或生产修复的实现缺口。完整模块回归及双 APK 已由 PSC-E CI 47496541419 验证；Keystore/SAF/跨 APK 设备互操作 NOT_RUN | VERIFY_PENDING | PSC-E 完整 CI 47496541419 SUCCESS；Keystore/SAF/跨 APK 设备互操作由真机环境补验，不扩展协议或权限 |
| GOV-DOC-LINKS | 9个历史测试路径已恢复为固定提交链接；现行等效测试映射仍未逐项复核 | OPEN | 核对现行/历史保护映射，不凭文件名认定等效；历史证据见职责表及原台账 |
| GOV-DOC-HISTORY | 历史检查点 528a4c7 曾无法按 UTF-8 读取；已从父提交恢复，损坏版本独有内容及根因未确证 | CANDIDATE | 有需要时对照历史 Git 对象；不将恢复宣称为独有记录完整性证明 |

补充已知证据（不改变上述旧事项状态）：R10-003 实际异常节点附件、路径、大小、SHA 已核验，其他容量/设备路径未穷尽；L10-001/002/003 及拦截已有部分真机正向证据，历史未覆盖分支保留待验；D01-001～012 曾通过工程门禁，仍有设备边界待验；BP-007 同步 I/O 仍有源码缺口，BP-010/011 Android 实测未完成。具体证据见[收敛前完整审计台账](https://github.com/ttiaogou/FRDM/blob/4dddea282444646bb7a6df8b59f0b0353488b690/docs/audits/AUDIT_REGISTER.md)及[收敛前完整检查点](https://github.com/ttiaogou/FRDM/blob/4dddea282444646bb7a6df8b59f0b0353488b690/docs/audits/AUDIT_CHECKPOINT.md)；本次不重新裁定其他历史问题。

[当前检查点](AUDIT_CHECKPOINT.md) · [职责归属表](RESPONSIBILITY_MAP.md) · [R09-F 真机清单](FRDM-PP-R09-F-APK-DEVICE-REGRESSION.md)
