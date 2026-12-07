# AUDIT_CHECKPOINT — PP 当前治理检查点

## HTA-B-29 首批 — 页面实际结构与媒体返回来源（CI_PENDING）

- 基线 PP-DEV `4b900a29b015f0e85726492d92f4630d09742dfb`，基线 CI [47773438686](https://github.com/ttiaogou/FRDM/actions/runs/47773438686) SUCCESS。并行 BIR 文档提交 `a416f66c6a8283e7d00216c6e9ca01b1ec984d73` 仅涉及独立审计材料，本批基于其最新树叠加，不覆盖。B-41 架构返工与 B-10 不重做。远端 GitHub 接口施工，无本地完整 Gradle/Android SDK。
- 原 AccountBrowseSessionSnapshot 中 detailActivityClass 替换为实际确认的 detailPageKind，原 owner/状态/清理路径不变；媒体返回消费已确认 IMAGE_VIEWER/VIDEO_VIEWER 而非 Activity 或调用方布尔值，保留原来源、目的地、阶段和独立写权检查。实际资料页分支复用 isSayHiProfileSurfacePresent 的新鲜树及窗口复核；头像超时仅以真实聊天结构判定未进入，未知保持观察。
- 首批 CI [47775785774](https://github.com/ttiaogou/FRDM/actions/runs/47775785774) FAILURE：架构、Freedom/OCR debug APK SUCCESS；App 1114 项唯一失败 PageRecoveryHandoffTest.dynamicDetailAlternateAndVideoPathsPreserveIndependentStructuralEvidence，既有 videoActivityMatches=false 必须返回 null，新增三锚点路径却确认视频。缺少独立设备证据，不将旧断言改为放行。返工基线 `fa8b269442c6660baef1897550a787fa4bc60e08`：将 MomoDynamicDetailFingerprintPolicy.kt 和 MomoPageInspector.kt 的视频路径及新增提名扫描恢复至首批前完全相同的 blob；纠正仅首批新增的冲突用例（旧用例不动），同步证据映射并补正常 Activity 下缺锚点/错包/冲突/截断负例。媒体返回来源、真实资料页及招呼读取变更保持。新 CI_PENDING，设备 NOT_RUN；无匹配 Activity 视频仍待独立真实证据。
- 招呼读身份复用原完整前景卡片 resolver、目标包及容器唯一性；真实列表优先于陈旧 Activity/弱卡锚点，双强结构冲突返回 UNKNOWN。卡片写入的精确 header 目标、Activity、popup 安全/READY 及事务授权暂保持，真实转场证据缺失，不能以读取身份替代动作授权。原旧卡读取兼容路径保留。B29 仍 IN_PROGRESS，待 CI、真机正负证据及卡片写入独立合同。
- 原 B03 视频/资料投影、黄金媒体返回及 B02 前景卡片/列表测试补强；原 A04 私聊资料确认架构约束补强。返工只修改两个视频生产文件、一个本批回归文件、证据映射及两份治理记录，共六文件。不新增/删除文件，不改 AGENTS、规范、手势参数/算法或默认配置。组件回放与静态审查不等于真实设备验收。

## HTA-B-41 — 架构声明准入返工（CI_PENDING）

- 基线 PP-DEV `250e6a3f437689e5eaa546ad8734b839f52736a0`（B-10 已推送）。CI [47770903048](https://github.com/ttiaogou/FRDM/actions/runs/47770903048) 与 [47772864739](https://github.com/ttiaogou/FRDM/actions/runs/47772864739) 的动作/业务组均成功；架构 314 项均仅三处同源失败，均为现有 TargetAppReadinessController 内部唯一私有 DiagnosticReason 枚举未登记；构建作业跳过。
- 审核该枚举只提供结构化诊断 reason/level，不持有业务、授权、状态或调度；在原 RUNTIME_COMPONENT_CEILINGS 的 TargetAppReadiness.kt 项精确登记一次声明，不扩大其他文件/符号上限，不修改计数算法及原断言。既有责任归属检测新增同文件重复枚举与额外协调器的阻断负例；原生产、规范、指纹、手势及配置不动，无新增删除文件。
- 仅远端提交，静态范围核验后触发原完整 CI；新 CI_PENDING、真机 NOT_RUN。B-41 剩余 String relay/历史兼容及真机证据不在本返工范围，仍 IN_PROGRESS。B-10 业务组已通过上述 CI，但全量 CI/真机未验，不核销；B-29 不施工。

## HTA-B-10 — 个人动态访问同窗不同 Activity 授权连续性（CI_PENDING）

- 基线 PP-DEV `f4b44cf42a6d9c92d18f26d7ebbd38daf5f29fa6`；基线 CI 47770903048 动作/业务组成功，架构组失败，三处同源于 B-41 TargetAppReadiness.DiagnosticReason 未登记的 core/runtime 声明，APK 作业跳过。本批不混入 B-41 修复或 B-29 指纹治理。
- 根因：私聊/招呼 PersonalVisit.owns、附近 matchesChild 仅接受旧 Activity 的同窗代次变化；PersonalDynamicVisit.confirmIntermediateProfileReturn 要求旧 WindowRef 完全相等。合法同一访问内切换 Activity 时，结构证据存在但事务归属丢失。
- 现有 PersonalDynamicVisit 持有唯一原访问内导航证据，与已有 pending 动作共同生存；个人动态 tab 使用原 NAVIGATION_ENTRY 归因能力，既有统一入口转发导航事实至原 AI 访问 owner，附近复用 attachNavigation。仅精确 sourceCommand/window/generation、同包同物理窗口、非中间窗口、严格新代次、真实目标 Activity 与新鲜结构、COMPLETED 回执共同确认跨 Activity 归属；动态退出的中间资料页须回到原资料 Activity。旧动作不迁移，原 lease/READY/触摸/最终手势门禁和独立父页返回确认保留；不改手势算法、参数、指纹、默认配置、业务抽样及节律。拒绝冲突、未派发、未知结果和旧命令；未取得关联或实际结构时保持原只读重检。未新增状态所有者或第二导航账本。
- 复用 MomoIdentityProfileRecoveryTest（两 AI 父事务）及 BrowseGoldenClosureTest（附近正向完整返回、错误转场、UNKNOWN、NOT_DISPATCHED、触摸等负例），更新业务证据映射；模拟导航证据仅为组件回放，并非真机证据。待 CI、真机同窗 Activity 切换和返回证据；本批不正式核销，不进入 B-29。

## HTA-B-41 续批 — 模型、目标应用状态、业务周期 producer（CI_PENDING）

- 原始施工基线 PP-DEV `e1bc4ed7c8a841158751e4ddfe7391d138384e7f`；上一批 CI 47766543066 四个必需作业成功，CodeQL/Publish 跳过。施工期间 BIR-01-R1 文档提交 `eb0cc643de27d9db3b7c5ad5b3165603d15c6a9d` 与本批文件无重叠，按最新树叠加，不覆盖。
- DeepSeek 与 OpenAI-compatible 共享 HTTP transport 的请求/响应元数据、wire 阶段及捕获失败改由原 producer 发出 RunDiagnosticInput；实际 requestId、attempt、stage、HTTP status 与原运行绑定；观察事实 INFO、捕获失败 WARN，模型生命周期的真实故障不被替代。保留原显示文本、wire schema v1、正文脱敏、模型请求/响应合同。
- TargetAppReadinessController 从原决策分支声明稳定 reason、状态、窗口/Activity/代次、级别；普通未就绪是观察事实，缺配置 WARN、实际检查异常 ERROR；原 READY 与安全条件不变。AI 草稿周期使用真实请求/代次/任务与捕获 origin；模型异常、失败、重试、合法无发送及上下文数据事实按分支声明。动态浏览 44 个周期日志源点迁移为显式事件、category、result，已有窗口和 actionId 才传递，正常回执不冒充业务完成。均保留原业务动作、文案、调度及安全门禁。
- AppCompositionRoot 使用同一 RunDiagnosticsPort/RunDiagnosticsManager typed 入口对原 run 原子校验，原 scope 缺失仅显示；不补造关联、不将异步结果挂到后来运行、不新建日志仓库。保留旧 schema、仍有消费者的兼容入口；Momo/OCR 与 GestureRuntime 的周期 String relay 等余量未迁移，仍 IN_PROGRESS，不宣称全面退役。
- 既有 AI transport、状态观察和架构检查补充 typed 事实/真实异常级别/原 run 限制验证；无新增删除文件，不改规范、指纹、手势算法或默认配置。仅远端 GitHub 施工，CI_PENDING、真机与统一 ZIP NOT_RUN；本批不能正式核销 B-41。

## HTA-B-18 — 独立安全关闭及 B-11 首轮 CI 返工（CI_PENDING）

- 基线 PP-DEV `a768da7766d341ca32dd8a92d4ff87d79650a2d2`。用户裁决方案 A：仅精确待派发的安全关闭手势允许独立于普通业务 READY 检查，仍持现有写权、运行代次、owner、窗口与触摸/恢复保护。真实弹窗容器及关闭组件身份、边界、完整扫描和其他遮挡必须复验；不放开普通 READY，不新增敏感弹窗关闭规则。未派发退还次数，未知不重放。
- 退役 ACTION_DISMISS、NodeAction.DISMISS、旧浏览节点写入口及 BROWSE_NODE_ACTION；保留输入 FOCUS/SET_TEXT。迁移原回归与架构断言，新增错窗、移动/缺失组件、敏感弹窗、非绑定命令及未知结果保护验证。无新增/删除文件，未改规范、页面指纹、手势算法或配置。
- B-11 首轮 CI [47763895494](https://github.com/ttiaogou/FRDM/actions/runs/47763895494)：架构 313 项中两项失败（旧全局动作结构断言、dialog 分支 return false 定位）；动作安全/业务组成功。此次按真实物理返回链及独立分支检查迁移断言，不降低原安全要求；新 CI 待验。X02 未取得真实关闭控件证据，仍仅只读重检；不核销。
- B-18 CI [47765831046](https://github.com/ttiaogou/FRDM/actions/runs/47765831046)：314 项架构测试中两项失败（简单回调数量及旧语义关闭/外部弹窗字段断言），动作/业务组通过；B-11 原两处失败不再出现。本次以新物理关闭 listener 精确命令、代次、窗口、结果/清理和退化注入替代旧回调形状冻结，保留四个普通 callback 和原卡片检查；外部弹窗明确不提供容器/关闭身份、坐标、目标窗，旧语义入口禁用。仅迁移现有两份架构测试，未改变生产行为或放宽保护。
- 无本地 Gradle 或真机环境；B-18 关闭结果沿用当前业务观察契约，现场复核及完整 CI 待验。

## HTA-B-11 — 系统 BACK 退役（CI_PENDING，X02 能力缺口）

- 基线 PP-DEV `c429d26454ea21da15fa17910cb18d648de5ee0c`。用户明确禁止系统 BACK，所有返回/弹窗关闭通过真实控件及统一物理手势。删除 AndroidAccessibilityGateway 两条系统 BACK 平台执行分支及专属 verified/bound BACK 接口、GlobalAccessibilityAction.BACK 与 VERIFIED_AI_BACK 写权；保留其他全局动作及原授权。资料页普通返回继续使用共享组件定位、原事务 owner/租约、重试门禁及终态后目的地确认。现有精确窗口校验迁移为物理返回提交前检查。
- X02 dialog.h 真实关闭控件尚无现场证据；当前若仍存在独立 dialog.h，返回前使原重检样本失效，报告 PROFILE_DIALOG_CLOSE_TARGET_UNVERIFIED，保留父事务且不预约或消耗次数；不点击背后资料页、不猜测关闭坐标。仍需真实关闭能力与设备验收，非完整业务核销。B-18 安全弹窗处置和 ACTION_DISMISS 退役单列后续，不改普通 READY。
- 原 A04/A03 结构检查和现有窗口/授权行为断言迁移至真实物理手势契约；新增旧系统 BACK 符号的负向检测，收紧唯一剩余全局动作调用计数。无新增或删除文件，不改规范、手势算法/参数、页面指纹、默认配置。仅远端 GitHub 施工，未执行本地 Gradle；CI_PENDING、真机 NOT_RUN，禁止冒称关闭。

## HTA-B-41 续批 — 输入来源账本 producer 迁移（CI_PENDING）

- 基线 PP-DEV `cebb5bfdbd9470caa7d072a476587f58c5237adb`。B-36 CI [47758093271](https://github.com/ttiaogou/FRDM/actions/runs/47758093271) 四必需 job SUCCESS（架构、动作/业务、Freedom及OCR APK），CodeQL/Publish SKIPPED；读取时 workflow 汇总仍 in_progress，不冒称汇总已完成。
- 仅迁移已登记 B-41 的 InputOriginClassifier：原 String callback 改 RunDiagnosticInput；登记、settle、导航 ATTACHED/INTERMEDIATE/UNMATCHED/AMBIGUOUS、DESTINATION_OBSERVED、EXPECTED_REGISTERED/REJECTED 和 dispatch REJECTED 原分支直接产生 typed event；AppCompositionRoot 直接接既有 addDiagnosticLog。原日志文案、动作账本、时序、坐标、来源归因、导航票据、安全授权完全不变。实际 actionId、窗口、包、Activity、代次由原事实提供；未确认 actor/task/cycle 不补造。没有第二存储/导出入口。
- 显式语义：REGISTERED 和 DESTINATION_OBSERVED 缺 Activity 时保留 WARN，其余正常账本登记/结算、归因歧义/未匹配、原已知拒绝 reason 为 INFO；这些是归因/派发事实，不是独立 runtime 故障。原真实 AndroidGestureDispatcher 六个 reject reason 和 AndroidAccessibilityGateway PLATFORM_BACK_REJECTED 均核对为 legacy INFO；不从任意元数据字符串推断 severity。真实业务派发失败/异常的其他 producer 不改，未移除历史 UNMATCHED 例外或 legacy toEvent。类别保留原正常文案的 LIFECYCLE/INPUT/NAVIGATION；缺 Activity WARN 保留原警告触发。签名按 producer eventType/reason 稳定；不保留 timestamp/显示文本的偶然分类。
- 既有 InputEventObservationTest 两个用例增加 typed action/window/page、INFO/category/triggerLevel 对比、actor 不补造和导航关联断言；原归因行为断言不动。无新增/删除文件。当前仅 GitHub 远端接口，未执行本地 Gradle；CI_PENDING、真实 ZIP/事故连续计量 NOT_RUN。该批仅完成一个剩余 producer；仍有模型/状态及 cycle-bound String producer，缺精确级别、事件/因果绑定合同，不把固定 INFO 包装冒充整体迁移。B-10/B-11/B-18/B-29/B-02/B-21 原证据/授权限制不变，不扩范围。

## HTA-B-36 — OCR 单 IPC 实际退役（CI_PENDING）

- 基线 PP-DEV `d4032072c229c30b17eac90a3e22b379a5041bc2`；R6 CI [47756052346](https://github.com/ttiaogou/FRDM/actions/runs/47756052346) SUCCESS。用户明确“最终只保留一套 IPC 协议”，本批按单协议目标一次退役旧宿主/插件协议（旧 JSON IPC 停止支持），不要求修改识别算法、默认参数、签名权限或模型数据。
- 证据：现行 MomoChatMessageOcrProcessor → OcrManager → OcrPluginHost → 共享 IOcrPlugin → autoJsBinder → recognizeBitmap；MainActivity 发现/选择亦使用 OcrPluginHost。默认分支 code search 仅有旧客户端自身、两份 AIDL、服务端旧 Binder、检测/历史冻结及同名 UI 方法；固定 PP-DEV 核对 OCR 入口、全部插件 Kotlin 源码/唯一插件测试、相关 Manifest/Gradle、现行 OCR 测试与直接检测。默认分支搜索不冒充 PP-DEV 全仓扫描；本批现行架构 guard 对固定 checkout 全生产 Kotlin graph、旧 AIDL 和注册反查，编译与 CI 验证仍待执行。
- 整文件退役（3个）：app/src/main/java/com/freedom/ocr/PluginManager.kt、app/src/main/aidl/com/freedom/ocr/ipc/IOcrPluginService.aidl、ocr-plugin/src/main/aidl/com/freedom/ocr/ipc/IOcrPluginService.aidl。服务端删除 legacyBinder 全六方法、toLegacyJson、errorPayload、defaultOptions、旧 protocol 常量和专属 JSON imports，移除 Manifest 旧 action。OcrModelManager 删除旧 Binder 专属 ModelStatus/status/cachedSupportedModelIds；不改变 ensureInstalled、catalog、校验或下载行为，refreshSupportedModelIds 不属本次专属旧 IPC 入口，保留。旧模型选择 preferences 读取仍被 recognizeBitmap 消费，KEEP，不删除用户数据，不重置默认模型。
- 唯一 onBind：仅 ACTION_OCR 获得 autoJsBinder；旧、未知、空 action 在生命周期 generation 更新前返回 null。原签名权限、wake、onRebind/onUnbind/onDestroy、engine lock/cleanup/watchdog、共享 IOcrPlugin v1 AIDL/Parcelable、现行 host/installer、recognizeBitmap/detect 及诊断保持。旧 JSON 客户端不得连接新版插件；同一签名的新版主程序/插件配套升级。
- 现有 verify_boundaries.py 去除强制旧文件存在/双 AIDL 相等门禁，转为唯一共享连接、退役符号/旧 AIDL、唯一 action/category、签名权限、拒绝未知 action 检查。既有 A01 test_ocr_plugin_is_not_a_host_gradle_dependency 扩充当前树及恢复旧 AIDL/旧 Binder、跳过 action 判断、恢复旧 action、移除签名权限的负向验证；不删除用例/放宽安全断言。历史 pp_r00_freeze.json 不重写。OCR 架构与设备验收说明同步新合同。
- 仅 PP-DEV 单次原子提交；未新增文件，不更改 AGENTS/规范分片、手势/指纹、默认配置、现行识别结果及共享协议版本。无本地完整 Gradle 工作区，实际 Android Binder/升级兼容、签名拒绝、真实 OCR、完整自动化与 APK 新 SHA CI 均待验；未正式核销，其他 HTA 留项不变。

## HTA-R6 — 最终反向复审与集中防退化（PARTIAL；CI_PENDING）

- 固定返工起点 `e0af8ead2c12dad95385b24ce7779112f3364e8a` 至 R5 基线 `4b08047f66cb0ee5a65b4e1c517e2ebc817f2c77`：远端 compare ahead=8、behind=0、34 个变更文件、+1148/-563 行；无新增文件，删除仅专项授权的 1 Kotlin/6 XML。两端完整 Git tree（truncated=false）生产 src/main Kotlin 436→435 文件，6,203,694→6,224,259 bytes（净+20,565）；生产 Kotlin diff +633/-361 行，净+272。增量主要为真实子事务证据、命令绑定、私聊准备态分离、回执与退避、结构化来源及观测；非纯删减专项。未修改 AGENTS/规范分片、指纹策略文件、gesture 模块生产代码或 Gradle 配置。
- 最新 R5 [CI 47754815612](https://github.com/ttiaogou/FRDM/actions/runs/47754815612) SUCCESS：从实际 job 日志核实 Group 1 312 tests OK；Groups 2–3 六模块 Gradle BUILD SUCCESSFUL，BUSINESS_CAPABILITY_EVIDENCE_PASSED 289 current-run reports、13 capability groups；Freedom/OCR 两 debug APK 构建及 FREEDOM_DEV_APK_SIGNING_VERIFIED 通过。CodeQL、Publish 按 workflow 条件 SKIPPED，非正式发布。此前 R1 47745265124、R2 47746982627、R3 47752739020、R4 47753644120 通过记录均保留。
- 反向核验（定向当前 HEAD + 完整 diff/树，非再做八轮全仓语义审计）：A-03/B-06 消费实际 browsePageOwner/privateSearchCommandOwner 及原运行时 owner，旧 ownedBrowseDetailCommandConfirmed 不在 adapter/inspector；B-01/B-02/B-21 的普通观察式详情与真实恢复分离，AndroidRecoveryExecutionGate.assess 当前保留8处，观察式源/完整绑定与 strict send 合同分开；A-04 共用返回入口三条非派发路径进入 scheduleDeferredReturnRecheck，实际回执才进入 terminal，现有 AccountBrowseScheduler 单待办；B-34 原 programmaticActionLabel.contains/category 字符串控制已退役，滚动/点击 producer 有分类后传递；B-41 TouchInteractionMonitor 已直接接 addDiagnosticLog，其他 String producer 仍在；B-48/B-51 七文件确实不在当前树，专属 selector 测试和证据映射已退出，原菜单负例保留。历史冻结清单不重写。
- 本批补强原 A05 `test_unattributedScrollRecoveryDoesNotSynthesizeTouchEndOrRepeatPreparation`：对真实 pipeline 源码做两个内存退化——恢复 click-only 分类、fallback 改回 raw normalizedEvent；两者必须被同一 producer→consumer 检查拒绝。对当前 HEAD 用等价字符串谓词现场复核 1 正 2 负结果符合预期；正式 Python unittest 仍由本次 CI 执行。原 B03 `undispatchedReturnUsesSharedBackoffAndKeepsTheVisitUntilActualReturn` 扩展 WAIT_FOR_LIST_RETURN 两个退避周期各20次普通 coalesced event，断言原 callback 不被替换、500/1000ms 与原 visit/列表位置保留；防止普通观察把退避重置为300ms。不新增测试用例/文件，不修改已有预期和生产代码。
- 原 P6 10 个集中退化注入证据仍属于当时 SHA，不计为本轮重新执行；本环境无法通过 git 取得工作区（github.com DNS 不可达），没有完整 Gradle/Android SDK，因此本轮 Kotlin 实际退化执行 NOT_RUN，正式 R6 CI_PENDING。当前两处增强需在新 SHA CI 验证后才记工程门禁通过；不使用旧 CI 冒充新 SHA，不新增临时远端分支或变更正式 workflow。真机全部 NOT_RUN，正式核销不成立。
- 剩余明确未核销：B-10 同窗不同 Activity 真实导航证据；B-11 X02 安全关闭目标/系统BACK规则冲突；B-18 普通 READY 弹窗关闭自锁及 ACTION_DISMISS 规则；B-29 真实媒体/资料/招呼转场证据及指纹授权；B-41 剩余 producer 类型/级别/cycle 迁移和统一 ZIP 设备验证；B-02/B-21 标题完全缺失无可靠身份的安全留项；B-36 OCR 双 IPC 外部兼容单独复核。R6 不将这些留项改成 CLOSED，不重复已通过的施工，下一阶段按独立 B-36 与剩余实际证据/授权处理。

## HTA-R5 — B-48 / B-51（实际退役；CI_PENDING）

- 基线 PP-DEV `18c5bccaed8353042a24f7dfbc4aa840aa9d63c4`；R4 CI [47753644120](https://github.com/ttiaogou/FRDM/actions/runs/47753644120) SUCCESS；真机 NOT_RUN。用户此前明确批准 B-48 选择器及专属冗余测试、B-51 六个旧浮窗 XML 的整文件退役。仅此七个生产文件属授权删除范围。
- 引用证据：继承 P5/P6 已完成反查（本检查点原 B-48—51、B51、P5 退役和冻结清单记录），以 P6 `566c9c51244864ddac85cfc6dfddbde8522e4173` 与本 HEAD 的非文档 Git tree blob 差异逐项核对 21 个变更文件：选择器/旧资源/动态名称无新运行时引用，仅 test_lifecycle_recovery.py 原负向断言。当前六资源、选择器 SHA 与历史冻结清单相同；当前 manifest、styles/strings、菜单工厂、FreedomUi、app Gradle/debug shrink 规则及插件/gesture manifest 均已定向读回：无旧资源引用、别名或动态装载，getIdentifier 仅 Android alertTitle，现行菜单仍使用 visualizer/export。无本地完整仓库，未冒充本轮全仓重新扫描；使用原固定基线反查和完整变更范围增量验证。
- B-48 RETIRE：删除 `app/src/main/java/com/freedom/adapters/social/momo/MomoOcrTextSelector.kt`（internal selectPrimary，旧双识别器中文优先/Latin fallback）。现行 MomoChatMessageOcrProcessor.recognizeCrop 仅一次多语言 recognize，使用 reconcileWithTokens 后将完整输出写入既有 primary 字段，legacy latin 字段空；旧 reconcile 字符串包装此前已退役，本批不重复改。唯一剩余测试调用为 `OcrProtectionTest.kt` 中 MomoOcrTextSelectorTest 两个专属用例（chineseResultIsNeverPollutedByUnalignedLatinTokens、latinIsUsedOnlyWhenChineseRecognizerReturnsNoText）；删除该无生产调用的孤立测试类及 business_capability_evidence.json 中两处对应注册/方法映射。不删除测试文件，不改剩余断言，保留真实多语言/Token、视觉证据、质量、原识别结果和历史字段。
- B-51 RETIRE：删除 `app/src/main/res/drawable/ic_floating_capture.xml`、`ic_floating_clear.xml`、`ic_floating_close.xml`、`ic_floating_hierarchy.xml`、`ic_floating_logs.xml`、`ic_floating_more.xml`（同目录）。保留现行 visualizer/export/launcher 与两个实际菜单入口、人工节点检查、统一导出；原 test_observability.py、test_lifecycle_recovery.py 菜单负例保持不变。pp_r00_freeze.json 是历史固定基线证据，不重写历史文件身份。
- 实际退役七文件（生产 Kotlin 1、XML 6，合计 3451 bytes）；仅修改既有 OCR 测试文件、业务证据 JSON、三份治理记录。未新增文件、未改规范/指纹/手势/默认配置、未修改其他兼容链。B-48/B-51 工程门禁待本提交 CI；设备、真实菜单和 OCR 安装/识别验收 NOT_RUN。R4 其他证据/授权限制及 B-41 残余生产者继续保留原处置；R6 反向核验、集中退化/交付检查待执行，B-36 单列。

## HTA-R4 — B-10 / B-11 / B-18 / B-29 / B-41（分项处置；CI_PENDING）

- 基线 PP-DEV `2cafc4e85d38aea25c5716d73fd9b9fb3e307aed`；R3 最终 CI [47752739020](https://github.com/ttiaogou/FRDM/actions/runs/47752739020) SUCCESS，设备 NOT_RUN。
- B-10 KEEP/RETAINED：当前 PersonalVisit.owns 与 plan/reserve/submitPersonalVisitAction 各异步时点的 lease/window/真实动作核验复用原 PersonalDynamicVisit。不同 Activity 的同窗代次缺合法资料→动态转场与错误同窗负例；不得删除 Activity 约束或重建执行器。证据缺口单列，非已核销。
- B-11 OPEN/X02：submitVerifiedProfileBackNavigation 的 dialog.h 分支仍使用既有系统 BACK；02/04 明令不得用系统操作替代物理组件；inspectProfileReturnSource 证据仅证明弹窗和资料源窗安全，未证明当前弹窗自身安全关闭组件。原例外是冲突遗留，不是授权；禁止扩展，等待精确节点树/返回结果或正式规则裁决。本批未改该分支。
- B-18 OPEN：AndroidAccessibilityGateway.performNodeAction 先普通 READY，MomoGesturePageReadinessInspector 识别 blockingOverlay 即拒绝普通手势，故已验证局部关闭仍可能自锁。AccountBrowsePopupExecutor 现有非敏感判断、明确物理目标、NOT_DISPATCHED 后同签名/窗口/边界复验及未知禁止重放均保留；现行04不授权扩大 ACTION_DISMISS、通用 READY 绕过或新独立授权。待确证局部关闭的精确 command/窗口/安全扫描合同；未宣称故障已修。
- B-29 LIMITATION：MomoDynamicDetailFingerprintPolicy.videoMatchedPath 仍消费 videoActivityMatches；原合法结构、媒体父详情及业务授权保持。缺真正视频/资料/招呼转场结构证据与指纹修改授权；不改变指纹和媒体判定，不以单组件替代页面身份。
- B-41 第一条现行 producer 实际迁移：TouchInteractionMonitor 的 START/END/END_UNPAIRED、SUMMARY/RESET 从 String callback 改为 RunDiagnosticInput，AppCompositionRoot 直接接 addDiagnosticLog，原 MonitorStoreRepository/recordInput/recordTypedInput 与统一 ZIP 沿用；无第二日志入口。原 UNKNOWN 触摸边界 WARN、INPUT、WARNING_OR_UNCERTAIN 与截图 triggerLevel 保留，摘要/复位 INFO，服务生命周期摘要由调用方显式指定 LIFECYCLE。明确 producer-owned reason、eventType、component 形成稳定签名（历史推断的时间前缀不继续复制）；不推断物理人类输入，不补造任务或 Activity。原显示文案/计数保持；既有 InputEventObservationTest 新增严重级别/触发等效、签名文案独立、配对计数与复位保护。其余 InputOriginClassifier、模型/状态及 cycle-bound legacy String producer 尚未全部迁移；原 toEvent 及历史 schema v1 保留，不能删除仍有生产消费者的兼容入口。真实导出与事故连续计量仍待验。
- 本批仅实际实施 B-41 上述一个 producer 的切流及五项处置登记；不改手势算法/参数、指纹、规范、默认配置、发送门禁，无新增/删除文件。仅远端 GitHub 接口，无本地完整 Gradle；CI_PENDING、设备 NOT_RUN；不把保留/冲突/部分迁移标记为核销，不提前进入 R5。

## HTA-R3 — A-04 / B-34（返工实施，CI_PENDING；未核销）

- 基线 PP-DEV `09415318b41b4bf3dc574c9dfddf268b0fb9b89f`；R2 CI [47746982627](https://github.com/ttiaogou/FRDM/actions/runs/47746982627) SUCCESS，R2 真机 NOT_RUN；标题完全缺失的可靠身份留项保持。
- A-04：共享 dispatchBrowseReturn 对缺目标、预约失败、NOT_DISPATCHED 统一交原 Runtime 单待办步骤与 RecoveryScheduler.readOnlyRetryDelayMs 的 500/1000/2000/5000/10000/30000ms 有界退避；保留原 visit、列表位置和阶段，未派发不进入目的页验证、不消耗派发次数、不刷新返回验证期限。实际返回结果或合法阶段转换重置退避；仍重新读取页面及实时定位返回组件，不重放原命令。原返回位置双样本与正常读取、节律不动。
- B-34：动作关联 kind 与显示 label 同次写入原 session；触摸同期事实使用布尔值，证据 kind 使用 enum，原日志 category 由 kind.name 投影。原 ledger 确证与真实触摸/明确外部来源/未确证重叠分开，局部关联、启动布局、图片阶段不能覆盖需要安全复核的输入；未知不升级为 SELF_INJECTED。删除原 contains 文案控制及 category 字符串控制，未新增授权中心或恢复事务。
- 在既有 BrowseGoldenClosureTest、MomoBrowsePageEvidenceProtectionTest 及 A05 检测扩充退避、同 visit、命令新鲜性、文案改名、实际来源及重叠负例。未新增或删除文件；手势算法、参数、页面指纹、默认配置、规范和其他批次不改。仅远端 GitHub 接口，无本地完整 Gradle 环境，静态定向复核后提交；本批 CI_PENDING，真机 NOT_RUN，不核销。B-10 等 R4 项及 B-36 独立复核不提前施工。
- R3 首轮 CI [47750545221](https://github.com/ttiaogou/FRDM/actions/runs/47750545221) FAILURE：架构、Freedom/OCR debug APK 构建 SUCCESS；业务组 7 项失败（1 项详情启动布局分类，6 项正文/评论读取或返回）。根因：旧 AndroidAccessibilityEventPipeline 仅给 VIEW_CLICKED 补 inputOriginDecision；滚动仍为 null，R3 严格的未分类安全复核将正常滚动误送恢复。修复同一 pipeline 既有 classifier 的 VIEW_SCROLLED producer 接线，保持 AI、去重、统一入口、来源算法和安全复核不变。既有 B03 Android/业务夹具用真实 InputOriginClassifier 补齐生产输入契约，未伪造 SELF_INJECTED；保留原阅读屏数、节律、返回和启动/晚期分类断言，新增真实 pipeline ledger/错窗/无账本以及未分类/同期触摸负例。不改变断言期望或业务算法。基线 `a2bc80d8a7cf6f744652561ea03b376f17349518`；修复 CI_PENDING，真机 NOT_RUN，未核销。
- R3 第二轮 CI [47751370947](https://github.com/ttiaogou/FRDM/actions/runs/47751370947) FAILURE：架构、Freedom/OCR debug APK 构建 SUCCESS；app:testDebugUnitTest 已执行且日志未报测试失败；唯一失败任务 business:compileTestKotlin，BrowseGoldenClosureTest.kt 同一函数的 origin 文案字符串与 InputOriginDecision 局部变量重名（1826/1836）。仅将后者改为 earlyOriginDecision 并同步两处引用；原断言内容、数量及全部生产代码不变。静态核对该函数局部声明唯一、差异限于变量改名与治理记录。基线 `bce77459a3c75208170519c2a5646976eff42b5a`；第三轮 CI_PENDING，完整 business 测试及真机仍待验，未核销。

## HTA-R2 — B-01 / B-02 / B-21（返工实施，CI_PENDING；未核销）

- 基线 PP-DEV `3088d1903274a5e326689d31c3258a221e585c2c`，R1 修复 CI [47745265124](https://github.com/ttiaogou/FRDM/actions/runs/47745265124) SUCCESS；R1 工程门禁通过，真机仍 NOT_RUN。已阅读 AGENTS.md、适用分片、专项方案及治理台账。
- B-01：核查 R1 HEAD 的11处 AndroidRecoveryExecutionGate.assess。原1666恢复准入、1993招呼主列表首次准入、4158/4218真实列表检查点恢复分支、9822拒绝/冲突返回、10100已确认返回的异常重试、10985/11013不可读延期/历史安全返还保留；普通已持有父租约的观察式详情接纳不再执行恢复准入/重新 claim，普通已确认详情读取、身份准备与正常观察式返回移除恢复门禁（原4433/4489/10234）。原平台最终派发安全、发送证据及真正恢复双样本不变。
- B-02：已选未读 OPENING_SESSION 未具备 composer 时，接既有隔离结构搜索；已绑定、观察式访问用当前消息区窗口+会话键+真实父租约，不使用完整 composer/surface 绑定。Momo 实际 resolveChatDetailSearchSwipeViewport 退役 composer 必须存在的判断，但存在的 composer 必须仍属同一窗口；保留实时结构、标题、窗口、唯一可滚列表、遮挡及安全范围。普通消息批次回调不接受 composer 缺失的私聊数据；历史、未决发送及 OCR/模型/发送严格门禁原样保留。标题完全缺失或页指纹不成立仍不放行：缺可靠同联系人证据，原 reader/fingerprint 合同未获修改授权；明确留项，不冒充闭环。
- B-21：观察式详情双样本使用本次真实消息区及会话证据，允许已确认详情暂缺输入框。身份捕获继续复用原 ObservedPrivateChatIdentityTarget/Adapter/真实 profile return；空 surface 只是准备态，真实 ID 和返回可先确认，完整 surface 在同一会话窗口新鲜出现后才接续业务；错误窗口、错会话、旧代次、截断扫描及冷启动仍拒绝，身份冲突仍需安全返回，不降低发送绑定。历史手动详情仍需完整绑定证据，历史键只在双样本/真实准入完成后赋值，不改持久化及遍历规则。
- 在既有 PrivateMessagesGoldenClosureTest 增加同一黄金搜索场景的无输入框变体、完整父租约普通观察式无输入框采集/返回后等完整绑定才业务接纳变体、错窗/标题等负例；原测试仍执行。迁移现有 A05 定位与安全断言至实际新证据链。无新增/删除文件；不改 AGENTS、指纹算法、手势算法/参数/默认配置。未独立运行完整 Gradle/架构 unittest，远端 CI_PENDING；Android 实际页面指纹、头像采集/返回、空输入框及设备行为 NOT_RUN。未核销；下一批 R3 在工程门禁通过后进行。


## HTA-R1 — A-03 / B-06（返工实施，CI_PENDING；未核销）

- 基线：PP-DEV `e0af8ead2c12dad95385b24ce7779112f3364e8a`；原基线 CI 47708013632 成功。已阅读 AGENTS.md、适用规则与治理文件；本次仅修改 R1 直接相关文件，不修改规则、指纹算法、手势算法/参数、默认配置或其他返工批次。
- A-03：撤除 UNKNOWN/NON_CHAT 即归属的旧推断；同根复用既有 BrowsePageEvidence，由 AccountBrowseRuntime 的阶段、真实卡片回执/当前 visit、地点关联及原导航恢复路径提供正向证明。UNCLASSIFIED 保留既有父租约但不确认子页；RunSessionCoordinator 的只读保持、正式接纳及原写权机制不变。
- B-06：删除命令 ID 非空及私聊搜索前缀的正向空 Activity 授权；现有父租约与实际 pending command/visit、当前窗口及结构证据共同确认，统一安全检查成功后才投影 transactionChildWindowConfirmed。保留附近、相册/发送、评论、个人访问的实际事务与目标校验，以及原全局写权、遮挡、窗口/代次校验。地点返回继续消费原关联窗口证据。R2 的普通读取/身份与恢复门禁未提前修改。
- 测试：在既有 MomoPageObservationProtectionTest、BrowseGoldenClosureTest、PrivateMessagesGoldenClosureTest 中覆盖未知、误归属、正向实际子页、错误代次、伪命令、过期命令和遮挡；更新旧架构结构断言以检验新 owner 证据，不删测试文件。本环境只有 GitHub 授权接口，无完整本地 Gradle 工作区；远端 CI、实际 Android 连续派发及真机回归待验，不记录为通过，不正式核销。
- R1 首轮 CI [47744739714](https://github.com/ttiaogou/FRDM/actions/runs/47744739714) FAILURE：架构 311/312，唯一失败为 A05 的 test_private_detail_search_settle_rejection_releases_only_its_request_and_recovers；动作安全及业务闭环组 SUCCESS，后续构建跳过。根因为 R1 将手势结果接线从 lambda 改为 GestureExecutionListener.onResult 后遗漏该用例的旧文本定位。修复仅在既有 test_lifecycle_recovery.py 中显式定位实际 listener/onResult，限定回调范围；原六项恢复断言、去除恢复交接的独立负向退化断言均保留，新增定位唯一性及边界存在断言。按现行源码复核正向和去除恢复调用负向均符合预期（非完整 unittest/Gradle 执行）；生产源码不改，修复提交 CI_PENDING，设备 NOT_RUN，未核销。


## STG-E2 三来源动态执行接线（CI_PENDING / 设备 NOT_RUN）
- 基线 `a2fab2c5ab1c44b85cc252de8f9d2b6b08c7fd77`，E1 CI 47639128752 SUCCESS。原两 AI 身份访问在共同 ID 读终态后接 PersonalDynamicVisit 与 submitPersonalVisitAction，原 lease/实际窗口/唯一 pending 及原返回确认保留；附近不采 ID。动态子页精确命令复用原统一 READY 能力，普通 AI 动态页不放行；原窗口同一资料页的实际后续退出复用共同实现。原 B01/B02 支撑及 B03 增加正负用例，不改原断言。当前 CI、真机及集中退化待验；已知数量但标签不可操作的有界定位缺实际节点证据，暂保留 Blocked。详见 STG §6.7。

## STG-E1 个人动态平台动作执行共用（CI_PENDING / 设备 NOT_RUN）
- 基线 `ceb8ce8c447e1cc2a57fd97d178bb32d6d17c5fb`，D CI 47637971835 SUCCESS。原附近动作构造/实际手势/回执迁移至现有 MomoSocialAdapter.submitPersonalVisitAction；附近实际切流，父事务与统一门禁不变。原回归/架构检测继续执行，未改原断言。E2 尚未开始接 AI 两调用方；需保留原身份与返回证明、独立访问命令及精确写权。详见 STG §6.6。

## STG-D 个人动态访问执行迁移（CI_PENDING / 设备 NOT_RUN）
- 基线 `58ad702cc4bc49f015b2335d675588c1a2cff352`，C CI 47636204638 SUCCESS。现有 NearbyBrowseRuntime.kt 提取 PersonalDynamicVisit，原附近主事务实际切流；每访问独立采样、阶段、回执/返回等待，父保留唯一 pending、选择、导航归属、实际列表确认及诊断。原随机/阈值/无进展/互关/底部/12s 等待、手势、平台及指纹不变。原 B03 补共享实例独立性测试，原断言保留。E 尚未接入私聊/招呼。当前 CI、退化、真机待验，NB-DEVICE-001 不核销。详见 STG §6.5。

## STG-C ID采集执行共享（CI_PENDING / 设备 NOT_RUN）
- 基线 `99f94985f9f5b773bb96fd6ead60462d5287a255`，B2 CI 47634370840 SUCCESS。两入口接入 MomoSocialAdapter.advanceIdentityProfileCapture、ProfileCapture.readVerifiedProfile；旧两套 dispatch 退役，原状态、回执、租约、返回及父业务结果处理不变。共同超时退休；附近 ID 不接入。原 B01/B02 支撑测试与三处架构结构断言迁移，保留原保护、待CI及真机；STG-G01/G02 尚未核销，下一步 D。详见 STG §6.4。

## STG-B2 中间导航归属与精确命令准入（CI_PENDING / 设备 NOT_RUN）
- 基线 `b7a4644595c7b71e19b704b39845670a011eb3cb`，B1 CI 47631237404 SUCCESS。原 ZIP seq317/328–344/349–352 已复核：792 中间弹窗，791 真实窗口，NULL 包名窗口事件仍按原过滤，已接受目标包内容事件提供同代次窗口证据。
- 在 InputOriginClassifier 原有限票据内一次性补证；NearbyBrowseRuntime 在实际新鲜 Profile 时消费，原 route owner 重检；普通空 Activity 不放行，仅附近已归属子页精确 pending command 复用 transactionChildWindowConfirmed。保留最终 lease/window/遮挡/返回定位、物理手势及目的地确认。原 B03、输入归属、READY 测试补正反例，G07 保留，G11 设备 VERIFY_PENDING。详见 STG §6.3；C 尚未开始。

## STG-B1 共同资料页投影（CI_PENDING；B2未完成）
- 基线 `f5de6873181e07a04e030e7afbfbff26cf3e40a3`，CI 47629829285 SUCCESS；本轮 B1 共享结构、两条 ID 采集准入、同次根投影复用，原 B03 适配测试补真实夹具与正负例。原手势/租约/动态数量阈值不变；详见 [STG §6.2](../tasks/active/FRDM-STG-subtransaction-governance.md)。
- G11 不返回事故仍 OPEN：真实窗口 Activity 空时 TargetAppReadinessController.evaluate/isReadyForWindow 仍阻断附近模式；B2 须完成导航因果与统一命令绑定的等效安全证明。不能仅改窗口匹配或伪造 Activity。未核销。当前 CI/设备待验；下一步继续 B2。

## STG-A 接手、准入裁决与最新故障（实现未开始）
- 仓库 ttiaogou/FRDM / PP-DEV；接手基线 `e520d120e3632ddcebc65efe9f700002fd1976ee`（仅原 STG 文档提交，未见 Codex A/B/C 生产提交）。[专项施工任务与36对象处置表](../tasks/active/FRDM-STG-subtransaction-governance.md) §6.1 是当前阶段检查点。
- G07 用户裁决保持未知/无数字/0–5 直接返回；新增 G11 对应现有 NB-DEVICE-001 中间窗口误关联事故。已复核原 ZIP seq328/329、349–352 与 InputOriginClassifier、NearbyBrowseRuntime、AppCompositionRoot、统一写权调用链。B 优先修复归属衔接及资料共同投影。禁止放宽最终授权。
- 本阶段只改任务文档、NB-DEVICE-001 及本检查点；未改生产、测试、规范或其他任务；静态证据/入口核对完成，Gradle、CI、真机 NOT_RUN，未核销任何事项。原未结事项（含 URV、BLR、PSC）继续有效。下一步 STG-B；独立阶段完成后及时提交，不保留未闭环半成品。

## URV-E 复核返工：详情返回终态与目的地分离（CI_PENDING）

- 复核基线 `3188d983683d2fa9e790ee575842bdb7a29a3f6a`，[URV-D CI 47606195976](https://github.com/ttiaogou/FRDM/actions/runs/47606195976) SUCCESS；不是本轮修改的验收证据。
- 缺口：详情物理手势终态后过早清除图片评论访问，若仍在原详情，失去 owned sheet 准入并转刷新恢复。保留访问至目的地确认；原窗口/指纹、原列表快照、原评论结构连续双样本、无未授权遮挡、原自动操作门禁均成立才重定位组件；每次新命令 ID，终态后旧命令无写权。无需第二次系统 BACK，不重读、不重新打开评论，不提前确认返回或滚动。原 B03 入口增加完成但原页未离开后复核、重试及旧命令负例；保留正常单击返回路径。
- D 已移除 CARD_SUBMITTED 及卡片第二次系统返回；LIST_SUBMITTED 仍作为实际招呼列表返回事实和异常卡片诊断，不是冗余第二层。X01/X02 保留证据边界。
- 同类地点动态缺口：保留原卡片归属至目的地确认，WAIT_FOR_LIST_RETURN 只接受确切的同一窗口、同代次、原访问账本且无新详情绑定；超时后原双样本与派发前复核路径重新定位组件。失去归属继续只读；确认列表或新内容后退役账本。独立 B03 负例保护新代次、异窗、新详情绑定与已退休账本。提前观测列表的阶段续接同时退休该次未完成返回命令，防止旧终态卡住 gestureInFlight。
- 清理已无生产语义的卡片中转接口链：MomoSocialAdapter 恒 false 实现、ChatPagePort 默认 false、TaskExecutor/FlowController 转发以及观察 Runtime 的旧中转 route 豁免。保留卡片入口导航、X01 现场取证及 LIST_SUBMITTED 真实返回事实。相关业务、适配与架构测试未发现旧接口消费者。保留独立 inbox 双样本和任务交接保护。
- 首轮返工提交 `0c051e40e95699178cf604aa0c59c14aed0e97fd`，CI 47608000982 核对时 IN_PROGRESS；第二轮 `a3b1761dfd35cc34f74a91b769d4cf3367d26fff`。新 CI、独立退化与设备 NOT_RUN。URV-E 尚未完整验收，不宣称全部闭环。

## URV-D 招呼列表交接与附近浏览返回（CI_PENDING）

- 基线 `d7bd8693028e23e409f26491de8b77cb1ff6391e`，URV-C [47605338311](https://github.com/ttiaogou/FRDM/actions/runs/47605338311) SUCCESS，架构、业务及双 APK 构建通过。按 PP-DEV 条件 CodeQL/发布 SKIPPED，真机 NOT_RUN。
- T03：现有招呼 owner 持有 checkpoint 与返回意图，公共 GREETINGS 组件定位、物理手势、真实终态后更新 LIST_SUBMITTED。删除 CARD_SUBMITTED 及第二次系统返回；卡片继续是进入列表入口，X01 非预期实际出现时只读、原 incident 入口取证，不授予退出动作。普通 inbox 原独立双快照与租约交接保留。
- T02：附近资料/动态复用 PROFILE iv_back，保留原 count、footer、child owner、WAIT_RETURN 与原理由重检；派发前再次观测当前组件。ADMITTED 不消费 pending；COMPLETED 记录原 NEARBY_BACK_ADMITTED，列表观测仍独立。B02/B03 原入口补排队、终态、交接和返回确认；现有页面测试补 T02/T03 与卡片负例。
- 工程 CI_PENDING，真机 NOT_RUN；X01 CONDITIONAL_COMPATIBILITY 尚未真机验证，X02 DEFERRED_EVIDENCE 不阻塞已证实范围施工；E 尚未准入。完整验收依实际提交 CI。

## URV-C 第二轮 CI 返工（CI_PENDING）

- 提交 `cb0c424b0909fcd8f9c307e43e90c27f386ff47f` 的 [CI 47604772971](https://github.com/ttiaogou/FRDM/actions/runs/47604772971) FAILURE；Groups 2–3 全部 SUCCESS，Group 1 为 307 项中 1 项失败，Group 4 未运行。
- 唯一失败为资料页架构检测使用全函数首次字符串位置，误匹配 sourceKey 内 dialogHPresent 以及两分支相同的派发前校验。按预约/终态、真实 dialog.h 例外、物理返回分别限定检测范围，保留全部旧安全条件并加强分支唯一性和终态顺序。
- 修改前用远端原源码复算新顺序，六项独立文本退化（两分支各自的复查、旧所有权、预约、目的地验证门禁、重复系统返回）均被新条件拦截；此为定向静态复算，不替代 Python unittest 或完整 CI。
- 本轮不修改任何生产代码及业务回归用例，完整 CI 待新提交确认；设备 NOT_RUN，D/E 未准入。

## URV-C 首轮 CI 返工（CI_PENDING）

- 提交 `37db611c426d46b74e36b7215e45ecb3f13b6af5` 的 [CI 47604250119](https://github.com/ttiaogou/FRDM/actions/runs/47604250119) FAILURE：架构 307 项中 3 项失败；business 1066 项中 2 项失败，Android Kotlin 编译通过，APK 发布门禁未运行。
- 私聊旧同步终态被额外调度一轮导致原回归观察到执行事实未消费；恢复同线程同步终态交付，异步回调仍走原 scheduler，ADMITTED 不消费且终态原子去重。原两项失败业务测试不修改。
- L10 门禁跟随招呼异步调用链，保留发送事实与最终样本持久化先于返回的约束，新增回调所有权与重复终态退化断言；资料页门禁检查迁移后的实际只读安全检查以及派发前复查，增加滚动/返回互斥断言。未削弱旧保护。
- 本次返工仅依实际新提交 CI 验收，设备 NOT_RUN。D/E 未准入。

## URV-C 工程验证检查点（CI_PENDING）

- 基线 `37218e67fb49b5648c5b90bffcd52f8f537d0cbb`，URV-B CI [47573360773](https://github.com/ttiaogou/FRDM/actions/runs/47573360773) SUCCESS。
- 候选代码：T01 私聊三处返回及招呼详情 completion/no-send/defer/隔离/重试迁移；T02 资料页公共定位与原 owner 的异步终态，真实 dialog.h 保留 X02；T08 拦截设置公共定位。新增预约/旧回调保护断言在已有测试中。
- B01 原入口增加排队事实不推进、终态仅消费一次且列表确认独立的异步回归；B02 原入口增加已确认发送持久化后异步返回去重回归。旧同步夹具合同保留。工程验证由实际提交对应的 GitHub Actions 执行；当前 CI_PENDING，独立退化未执行，真机 NOT_RUN。URV-D/E 未推进。

## URV-B 动态返回组件化

- 续接基线 b16e1b5320e08e557f16103b196ca5b0035ab8db，URV-A 完整 CI 47572151435 SUCCESS。
- 图片、详情、视频、地点及已归属内容恢复接入公共定位和异步手势终态。排队期间保留原访问，实际终态后进入目的地验证。已结束评论限定原返回命令和实际关闭组件，原位置连续确认保留。
- 浏览 Kotlin 定向回归通过。结构门禁按实际手势事实迁移，最终阶段 CI 待回读。URV-C/D/E 尚未施工，真机 NOT_RUN。

## URV-A 公共返回组件定位与手势事实

- 基线 `d0ae22b916c2d8ceb5ae972d23fcafef001dec69`。生产引用闭合确认动态详情/地点/恢复、聊天/资料页/招呼交接、附近及拦截设置入口。平台 BACK 保留底层 API；弹窗 ACTION_DISMISS 在现有独立处置链，X01/X02 保留原执行路径，X03/X04 延期。
- 现有 MomoNavigationController 负责 T01–T08 的只读组件证据，MomoSocialAdapter 复用现有 GestureApi 和一次性终态收据。目前业务调用仍保持原行为，URV-B 首先消费图片及动态返回组件。后续还需独立目的地验证及真机验收。

## NB-R5 真机部分验收与独立退化验证（CI_PENDING）

- 用户提供原 ZIP SHA-256 `166e2160069467e066b00899e4ec80262950f489f320d0bb3c59d71b4c15f0ee`；其中三次运行分别为较早附近（176事件）、公共动态（1838事件）、最新附近（1836事件）。最新 run `1796538666277-8edebf00` 169450ms，实际 7 轮启动、6 次选人、5 次点击完成、4 次 PROFILE 归属；正常闭环 seq35/74/85/96/116/117(动态3)/130/131/144/145/146。55、3922、33 三次动态选入 seq228/868/1456，分别 16/5/12 次滑动完成；不以取消、未关联返回或用户停止认定动态到底。混排候选 seq74/182 等有精确 unsafeEntryRows 数量和选区。无安装包SHA证明，不据此提升整体 DEVICE_ACCEPTED/PROTECTED。
- 反证：seq1142→1150→1158→1161 为自身点击误入 QuickChatVideoOrderRoomActivity，无安全返回组件；1197 返回无唯一来源，不能计自动恢复。incident-1158、587、651 有精确关联截图与节点树，1161 节点有效但截图 PLATFORM_CAPTURE_UNAVAILABLE，1913 旧窗失效拒绝两类取证；其余多处缺现场，不据局部成功宣称全覆盖。底部判断用户单独优化，速聊误入及公共动态不在本次防退化施工。
- 独立单点退化在本地隔离 Kotlin/JVM 副本实际编译运行，未推送退化生产源码；固定 HEAD `4c4303c62a86d673002a4fe60f108e9bf5d7043c`。生产 NearbyBrowseRuntime 全部非注释代码规范化长度17108/FNV1a c8a6cc11、6个既有附近测试及 fixture 10331/09f9db46；MomoPageInspector 的 NearbyNode/nearbyNodeLabel/projectNearbyPage 5022/e57ab78e、既有投影测试非 footer 前缀7345/5ab52eb7 均与远端规范化内容一致。仅替代平台/诊断传输依赖，独立执行生产业务/投影代码及原断言，不是完整 Android Gradle/CI、设备或底部识别验收。
- M01 固定首项、M02 未知列表滚动仍选人、M03 混淆导航ID、M04 反转动态数量条件、M05 动态完成后停止、M06 提前确认返回、M07 将ADMITTED视为完成、M08 绕过READY、M09 重复派发、M10 触摸丢弃访问：原6用例基线6/6，10/10退化被拦截。M11 丢入口标签、M12 允许风险行、M13 全页黑名单、M14 排除年龄图标、M15 允许裁剪行、M16 忽略遮挡：原投影前缀基线通过，6/6退化被拦截；未修改或注入 footer 识别算法。
- M17 保留上一轮选区、M18 未知动态滑动后退出访问：原6用例在两项退化下均6/6（SURVIVED）。既有 BrowseGoldenClosureTest.nearbyReturnAdmissionIsNotExecutionOrDestination 保留全部原断言，追加低数量返回后新一轮不同候选、进入动态55、UNKNOWN滑动后的原窗续接/新命令/连续滚动；同一基线重跑6/6，两项退化各1项断言失败，最终18/18 KILLED。独立测试范围内未发现其余幸存退化；不宣称全生产变异覆盖。
- 仅修改现有 B03 用例、原证据映射及两份治理文档，无新增/删除文件、生产代码/底部算法不变。新完整CI待执行；NB-DEVICE-001保持VERIFY_PENDING，不核销。

## NB-R5 附近专项原工程验收基线（历史 CI SUCCESS）

- 初始基线 `89210c76ac3859f289d92b16e5f12a5e56de2c18`，最终生产基线 [`2a961467451bef2a983530356c17adb006237a04`](https://github.com/ttiaogou/FRDM/commit/2a961467451bef2a983530356c17adb006237a04)；R1 `6045b67`、R2 `704f6ea`、R3 `61efc91`、R4 `6c2da9f` 及 R4 架构返工 `2a96146` 共五次提交、19 个既有文件，无新增/删除文件。原三条黄金入口及 B03/B05 既有文件、规范、公共动态业务行为未重建或放宽。
- 工程证据：[R1 47613577720](https://github.com/ttiaogou/FRDM/actions/runs/47613577720)、[R2 47614197869](https://github.com/ttiaogou/FRDM/actions/runs/47614197869)、[R3 47615235842](https://github.com/ttiaogou/FRDM/actions/runs/47615235842) SUCCESS；[R4 初次 47616716135](https://github.com/ttiaogou/FRDM/actions/runs/47616716135) 架构 4 项失败，原协调器收回生命周期判断并删除未登记诊断类型，未改检测。[最终 CI 47617704108](https://github.com/ttiaogou/FRDM/actions/runs/47617704108) SUCCESS：Group 1 307 项通过、Groups 2–3 通过、Freedom/OCR 双 APK 构建通过；CodeQL 与正式发布依 PP-DEV 条件 SKIPPED。候选产物及测试报告已上传，非正式交付。
- R1：共用正向行识别不变，保留精确入口标志，整行排除直播/聊天室及裁剪边缘；原三份结构复算为 6/3/4 个安全候选，不等同真机。R2：原账本关联业务 commandId、平台 actionId 与来源窗，首次子窗同 Activity/窗口代次续接。R3：原统一组件返回事务处理已证实误入页面；实际直播/聊天室无已证实返回组件仍为只读恢复。R4：同一扫描数量及安全区域、导航关联、动态数量、归属、返回决策进入原观测链；故障生产窗口、代次和租约在原 ingress 复核，同触发序号关联截图/无文本节点树，缺失或过期拒绝，不借用新现场。原容量/唯一导出保留。
- B03 原浏览入口的附近用例、原 MomoDynamicDetailFingerprintPolicyTest、InputEventObservationTest、RunSessionLifecycleProtectionTest、RunDiagnosticsStabilityTest 及既有滚动槽位测试承载自动化证据；该工程基线时独立退化及设备尚未执行，后续证据见上节；不据 CI 宣称 DEVICE_ACCEPTED/PROTECTED。
- NB-DEVICE-001 继续 VERIFY_PENDING：用同生产基线候选 APK 检查普通/直播/聊天室混排、>5 动态进入、≤5 跳过、精确「已加载全部」后单次组件返回附近列表、暂态遮挡和触摸恢复；若实际出现故障，导出原 ZIP 核对触发序号、窗口代次、截图、节点树、选区/关联/动态决策及缺失原因。真实直播/聊天室退出需进一步节点证据，资源/时效限制仍可能拒绝取证；公共动态故障不在本次范围。不核销。
- R5 仅治理文档更新，生产及测试源码不变；工程 CI 绑定上述实际已验证生产 SHA，而非文档更新 SHA。无需为刷新台账重复触发验收循环，后续以真机原始证据裁决。

## 动态浏览子业务职责与丰富度采集 · DB-D

- 返工提交 `4f1a6275ce898bc73ec42b94063146ab562d781c` 的 CI [47561756402](https://github.com/ttiaogou/FRDM/actions/runs/47561756402) FAILURE：架构及两 APK 构建通过，模块测试仅 `lateHeatOpensCommentsWithoutRestartingImageVisit` 失败（首图停留断言）。夹具初始 2 图、2 赞、评论数未知，评分约 7.30 属 LOW；后续评论数 129 才使热度为 MEDIUM。原测试以是否最终阅读评论推断初始 MEDIUM 停留，造成重叠区间之外的合法 LOW 样本失败。仅修正原测试按初始证据断言精确评级和停留区间，新增同 visit 评级不重建、迟到热度决策关联断言；不改变生产算法、随机节律、安全或原业务闭环。纠正提交 CI PENDING，设备 NOT_RUN。

- DB 专项针对性返工基线 `334345fb05da2052f367ff2a78ec21afbf4300c0`，原最终 CI [47560390740](https://github.com/ttiaogou/FRDM/actions/runs/47560390740) SUCCESS。复核确认四个缺口：详情恢复双样本通过但旧指纹未退役、部分采集失败没有覆盖既有有界重读、部分样本签名可能误验滑动/底部、初始图片请求缺失后不能绑定原 visit。返工仅在 AccountBrowseRuntime 原所有者和 ImageReadingProgress 中修复：已确认的新详情绑定退役旧子业务及未决动作，不改原列表检查点、不重放；每屏复用一次补采，部分节点只参与评分；滑动及底部验证须完整同窗证据（独立计数缺失不等同扫描不完整）；原 visit/run/指纹内补齐缺失图片请求，既有计划/进度/停留不变。B03 原主入口扩充四项独立回归，无新增文件、无规范或公共写权修改。最终返工 CI PENDING、设备 NOT_RUN；不得将旧 CI 或夹具当作新版本真机验收。

- 基线 `c7619f21b106f2b8e726da300569a0e0d365cc79`，生产验收提交 `f4f634dd25aacce2d5faaa0fb381b735e21d1c1f`。本提交仅补 B03 已有入口用例、证据映射和治理。最终 CI 按本提交实际 SHA 回读。
- DB-01/02、DB-16 RETAINED：动态列表正向识别、安全视口、位置匹配和同一位置双样本。DB-03/04/05 FIXED：原 Runtime 卡片派发证据与 Adapter 当前窗口投影。DB-06/07/08/09 FIXED：现有只读采集、独立指标及不完整结果。DB-10/11/12、DB-13/14/15、DB-17 FIXED：既有访问内阅读、迟到热度、受限动作及单主返回；公共写权及实际遮挡检查仍走原通道。
- V01–V05：生产投影、同窗/跨窗、缺辅助手势窗口、普通正文节点与未知评论数的 SIMPLE 逐屏、部分样本及缺视口负向。V06–V09：原图序及停留、低热与迟到热度、真实评论安全区域、打开未知、遮挡和中途恢复。V10–V13：视频免阅读、统一授权负例、稳定恢复和原列表位置；原业务与安全门禁套件继续执行。V14：同访问关联、质量、节点计数和缺失原因。
- 本地独立退化证据：移除窗口字段及断开生产投影、恢复手势窗口读取前置、未知评论数拒绝正文、初始图热度限制、重复 Back、跳过原位置校验、移除最终图片动作窗口校验均被原入口或结构门禁拦截。所有退化在独立临时副本中执行，未纳入分支。
- 真机 NOT_RUN。须用最终候选 APK 验证真实动态节点及评论布局、页面切换、用户接管和 Android 单次 Back 的实际目的地。详情见台账 DB-BROWSE-DEVICE。

## 动态浏览子业务职责与丰富度采集 · DB-C

- 普通详情逐屏读取并按当屏内容评分，图片在原计划完成后以当前热度决定可选评论，晚到指标不重建已形成的翻阅计划。
- 当前窗口和动作目标验证仍在既有手势及导航通道。普通推进及恢复消费一次新鲜页面证据；评论阅读结束交还唯一主 Back，仍须确认真实列表及原位置。
- 已登记迟到热度回归和原动作负向保护。DB-C 提交 `f4f634dd25aacce2d5faaa0fb381b735e21d1c1f` 已回读 9 个文件，完整 CI [47559786662](https://github.com/ttiaogou/FRDM/actions/runs/47559786662) SUCCESS。真机 NOT_RUN。

## 动态浏览子业务职责与丰富度采集 · DB-B

- 普通及图片内容请求从已确认的只读观察取得窗口；内容采集在同一活动根中复核访问指纹与窗口。图片序号的独立入口仍校验视口与唯一标签。
- 以原扫描预算保留同源局部节点和指标。局部扫描缺口不证明动作视口、浮窗状态或结束；普通详情缺 launcher 仍提供正文及评论数量证据。结构化日志只记录范围、质量及计数。
- DB-B 提交 `8d65de08c4d645de71ffcb896adec747cd97b3ec` 已回读 8 个文件，完整 CI [47559002242](https://github.com/ttiaogou/FRDM/actions/runs/47559002242) SUCCESS。真机 NOT_RUN。

## 动态浏览子业务职责与丰富度采集 · DB-A

- 审计基线 `c7619f21b106f2b8e726da300569a0e0d365cc79`，tree `b57f104eb2e5e0dea972fbabb6fb75474d0493c0`，基线 CI [47552978267](https://github.com/ttiaogou/FRDM/actions/runs/47552978267) SUCCESS。
- 当前页面投影携带同一次已验证根窗口事实。普通详情、图片和视频复用该投影，地点窗口保留原专用字段。卡片派发证据由原 Runtime 按完成状态、访问阶段、运行与窗口事实校验，原写授权继续独立裁决。
- 实际生产投影接线、窗口与遮挡负向保护由既有 Android 和架构测试覆盖。DB-A 提交 `3bb6f48d241c7155348100badebe03d501d15c6d` 已回读 10 个文件，完整 CI [47558273004](https://github.com/ttiaogou/FRDM/actions/runs/47558273004) SUCCESS。真机 NOT_RUN。

## 当前任务：BP-007 运行授权停止失败后的进程重启保护

- 仓库/分支：`ttiaogou/FRDM` / `PP-DEV`；本次基线 `f34dac3d75aa1fb69a074fd1e8c64e8d64cd1002`（PSC-H），基线 CI [47500625510](https://github.com/ttiaogou/FRDM/actions/runs/47500625510) SUCCESS。仅修复停止授权与进程重启交界。
- 原因：旧 monitor_running=true 在停止 commit 失败后可能残留；原进程 volatile 撤权不能跨进程。现有 MonitorStore 唯一 owner 增加负向停止记录，先原子创建记录再写原授权；恢复时记录存在、无效或读取失败均否决旧 true。正常持久授权恢复、同进程服务重连和业务准入不改；只有显式启动在 commit 与诊断运行成功后才清除记录。
- 任何一路持久撤权成功均返回停止持久化成功；两路都未确认时仍返回失败、保持当前进程撤权及既有清理，无法保证下一进程区分未留任何持久证据的停止与合法异常退出。无权限改变整个跨进程自动恢复契约，不假称彻底解决双失败。设备断电耐久性未验证。
- 测试：现有 RunSessionLifecycleProtectionTest 增加真实临时文件/重新构造读取器的旧 true 阻断、正常恢复、重复停止及无效记录保留；现有 test_entry_authorization 增加实际生产调用顺序、启动门禁及停止结果保护。不新增仓库文件、模块或平行授权 owner；新增的是内部运行时停止标记，不迁移原 SharedPreferences 格式。静态与回归测试、双 APK 构建由本次提交完整 CI 执行，当前 CI_PENDING；真机 NOT_RUN。前序完整检查点见基线 Git 历史。
- 下一步：核对本提交完整 CI，真机注入首选授权提交失败并杀进程/重连，验证停止标记和重新显式启动；双失败仍须单独授权跨进程恢复策略。

## PSC-H 综合工程验收与结项

- 仓库/分支：`ttiaogou/FRDM` / `PP-DEV`。本轮 PSC 实施基线 `01861bad7977af398023e47c56424ecc96717d09`（任务文档已登记、PSC-A 尚未施工，且包含此前 PDC-E 补充纠正）；方案审计基线为 `78631e9d41fa6d490a462d12bbfb6d9b8f26249c`，生产证据基线沿用计划记录的 PDC-G SHA `513c06812fa2fe1ca8be16211cd09b1a0669725e`。最终 PSC-G 生产验收 SHA：`7b079aee0709b32ef3fe9bf476e2b265261ad63e`。PSC-H 只更新现有治理文档，不改生产代码或测试。
- 阶段提交父链与最终 CI：A 首次提交 `281738f7f9525d31bbffa914b0abe6e400ac7764`（首次 CI [47485555977](https://github.com/ttiaogou/FRDM/actions/runs/47485555977) 的模块 job 失败），同阶段修正 `45e9ffff136f87682e6aab1c48026e7bb302b012` / [47486887263](https://github.com/ttiaogou/FRDM/actions/runs/47486887263) SUCCESS；B `1d9a31a24362fed8dfb4c14d4c69548a63f14d1d`（首次 CI [47491686638](https://github.com/ttiaogou/FRDM/actions/runs/47491686638) 的模块 job 失败），同阶段 fixture 修正 `174b53d08529a7dd6405909e374d9afb67b40861` / [47492514010](https://github.com/ttiaogou/FRDM/actions/runs/47492514010) SUCCESS；C `82fce686c07c132bacfc88bce242584bd1bceb35` / [47493549710](https://github.com/ttiaogou/FRDM/actions/runs/47493549710) SUCCESS；D `12605f29b4edf2bfe4f345073c8696416f36195f` / [47495173065](https://github.com/ttiaogou/FRDM/actions/runs/47495173065) SUCCESS；E `649595549c40e7f21f6ce2f6bc2c267da899aa57` / [47496541419](https://github.com/ttiaogou/FRDM/actions/runs/47496541419) SUCCESS；F `36394239dc3011d6494b18b7270c61fa91f518e8` / [47497570392](https://github.com/ttiaogou/FRDM/actions/runs/47497570392) SUCCESS；G `7b079aee0709b32ef3fe9bf476e2b265261ad63e` / [47499702299](https://github.com/ttiaogou/FRDM/actions/runs/47499702299) SUCCESS. Each final successful run completed the required architecture, module/business regression and two debug APK jobs. CodeQL, signature verification where no optional key was configured, artifact upload and publish steps were SKIPPED by workflow conditions; those are not counted as passes. Initial A/B module-job failures were followed by same-stage corrections and passing full CI, without weakening tests.
- H1 cumulative PSC-A～G diff, from execution baseline `01861bad7977af398023e47c56424ecc96717d09` to production SHA: 49 existing paths modified, zero added/deleted. Categories: 29 production files (`+1620/-473`), 17 test/architecture-test files (`+631/-46`), 3 governance files (`+82/-23`); net `+2333/-542`. No Gradle/build configuration, manifest, AIDL, persisted format or module-dependency changes. H adds only the existing checkpoint and register documents; the closure index is unchanged, and the production SHA remains unchanged.
- H2 architecture and contracts: parent history is linear on PP-DEV; no force push or cross-branch transfer. Changes stay within existing owners and their tests; no new manager, cache framework, state center, scheduler, export route, persistence format or default behavior. Existing authorization, operation-right, run/visit generation, message receipt, gesture/OCR and recovery gates remain in place. The cache-owner change in G binds the one-shot preload to exact contact/visit/run/task/window context; mismatch discards and queries current verified identity. Detached hierarchy snapshots remain read-only, target-scoped, and invalidated by existing lifecycle paths.
- H3 golden and negative-path coverage: the successful final full-module CI run includes `PrivateMessagesGoldenClosureTest`, `ReceivedGreetingsGoldenClosureTest`, and `BrowseGoldenClosureTest`, along with the business and action-safety suites. The CI run passed the module-test invocation, required gesture/business regression jobs, architecture gates, and both APK builds. Existing negatives continue to cover unconfirmed/duplicate receipts, wrong task/window/generation, unknown-send non-replay, failed return not advancing, persistence failure not treated as success, and evidence failure not granting write authority. Local Kotlin/Android tests were NOT_RUN because this workspace cannot resolve Android Gradle Plugin 8.7.3 and has no Android SDK; the full remote CI is the executed evidence.
- H4 synthetic pressure evidence, executed in the successful full module CI: `RunDiagnosticsStabilityTest.admittedProcessRowsRollWithConfirmedCyclesAndIncompleteCandidatesKeepOldSlot` repeats 100 private/greeting and 100 browse cycles with fixed rolling slots; `longNormalEventStreamRotatesWithoutErasingFaultOrLifecycleEvidence` processes 5,000 normal events while asserting the byte cap and preservation of fault/lifecycle evidence; `boundedFailureVariantsKeepLatestTriggerAcrossTerminalAndIsolateConflictingRoots` merges 100 repeats without adding incident timeline rows. `ReplyLedgerPersistenceTest.segmentQueueBatchingBoundsLedgerOperationsForSyntheticRecordSets` compares fixed 100/1,000/10,000 segment sets, asserting one encrypted publish/readback and no rewrite on exact retry. These synthetic cases establish their asserted bounds only; they do not prove all-store global capacity or real-device memory/latency bounds.
- H5 physical/long-duration validation: real device, paired installed APK interaction, OCR/SAF/Keystore/FD behavior, baseline-vs-final P50/P95/P99, and 5m/1h/5h/24h measurements are NOT_RUN (no device or install access in this cloud). CI built both debug APKs, but signing verification/artifact upload and publish were skipped; formal release acceptance is therefore NO. The outstanding stop-persistence-failure restart case may restore an old disk authorization and remains unresolved; synchronous stop persistence thread cost is unmeasured. Cross-root total storage budget and history-ledger absolute bound remain DEFERRED under the existing register; this work does not claim “no long-term slowdown.”
- H6 governance: PSC-G cache correctness is source- and CI-verified; same-contact cross-visit/run/task/window reuse is rejected. Device OCR/caller timing remains under AIOBS-012 and is DEFERRED. D01-013 detached hierarchy behavior is RETAINED with real-device ephemeral-text lifetime NOT_RUN. No broader open issue was closed by build results. Existing responsibility owner OWN-15 reflects the context-bound one-shot history slot. New/deleted assets: 0.
- PSC-H documentation commit and its CI are recorded in the final delivery report against their actual SHA; no production/test change is part of H.
