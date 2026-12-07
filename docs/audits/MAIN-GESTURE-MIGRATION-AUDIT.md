# Main 手势能力独立迁移：源码证据与准入边界

状态：定向深度审计已取得关键证据；全量反向调用、测试映射与生产迁移尚未完成，BLOCKED。不得作为已验收结果。
源分支 PP-DEV：b61a5b7eed16bdbefa381ceb5146ae64a2ac4412。
目标分支 main 审计基线：ca18bdd63228501ec84bee0cd47061b2aac06557。
范围：只读 PP-DEV；Main 仅写入本审计材料，不改 AGENTS.md、规范分片及旧分支。

## 1. 任务边界
用户要求独立手势系统，仅提供被调用接口，不参与其他事务。迁移保留算法、参数、必要安全校验、同源可视化、物理派发、手势自身排队/取消/超时/回执；不继承旧业务事务、任务调度、页面身份、READY、诊断、归档或恢复体系。
已读 Main AGENTS.md、00、01、02、04、05、06、07、08、11、13、14、15 分片及持续架构治理规则。04 要求授权与实际派发原子边界、精确代次/租约/窗口/目标/坐标/遮挡/互斥等必要新鲜性复核；这些权威判断须外部负责，不能因隔离删除保护。08 强制同源可视化，不可用须阻断。15 要求对应生产模块准入前建立唯一架构检测、测试登记及 Gradle 验证。

## 2. PP-DEV 模块逐项迁移裁决（基于已读取的源码及关键结构）
以下路径相对 PP-DEV gesture/，未声称所有分支及反向调用已经闭合。

| 文件 | 已核实职责/证据 | 迁移裁决 |
|---|---|---|
| gesture-core/.../GestureGeometryPolicy.kt | 坐标、安全区域、点击采样、垂直及曲线轨迹、五阶段时间参数化；依赖 GesturePoint/PathCommand/StrokeSpec/ScreenRect | 保留算法与参数，替换独立类型归属，回归验证 |
| gesture-core/.../GestureDynamicsPolicy.kt | 运动轨迹、速度曲线、释放速度、惯性估计、延迟采样；估计不等同实际平台动作 | 保留，校核算法依赖；不把估计当物理回执 |
| gesture-core/.../HorizontalSwipeConfig.kt | 水平滑动参数合同 | 保留候选，完整字段/默认值复核待办 |
| gesture-core/.../HorizontalSwipePolicy.kt | createSwipe、贝塞尔升阶、弧长、合法区域及持续时间，无 Android/业务依赖 | 保留算法 |
| gesture-api/.../GestureIntent.kt | GestureExecutionContext 直接持有 TaskLease 和 WindowRef；业务语义 FeedSwipe/ImagePagingSwipe/CalibrationSwipe | 重建独立输入合同，动作名称归一为物理语义，外部选择原策略参数；不引入 TaskLease/业务类型 |
| gesture-api/.../GestureTypes.kt | 执行状态、dispatchFact、GestureTerminalReceipt、listener 的业务目标证明与实际派发通知 | 保留真实物理结果语义；业务访问当前性归外部；通知只提供事实 |
| gesture-api/.../GestureApi.kt | captureContext 负责运行/窗口快照；execute、cancelActive 是外部入口 | 重建唯一窄接口；外部提交已授权上下文，模块不捕获业务归属 |
| gesture-runtime/.../GesturePolicyManager.kt | loadFeedSwipeSettings、selectFeedSwipe、selectImagePaging、selectTap、selectMotion；配置加载和算法选择 | 保留算法配置、选择及校验职责；以通用轨迹参数输入替代业务语义/偏好读取 |
| gesture-runtime/.../GesturePolicyPipeline.kt | captureContext 获取 TaskCoordinator.currentLease、isCurrent；执行流程及诊断 | 保留请求验证→算法→编译→审批→串行执行，不管理租约/页面/运行状态，不直接记录诊断 |
| gesture-runtime/.../GestureCommandCompiler.kt | 唯一不可变命令编译、几何构造、坐标/时长判断；含图片翻页及动态滑动选择 | 保留编译/算法逻辑；移除业务分类与目的标签作为授权依据 |
| gesture-runtime/.../GesturePolicyValidator.kt | validateRequestFields、validateAndApprove、validate、validateMovementSpeedProfile、validateTiming、连续路径检查 | 保留物理输入/输出约束和强类型审批；外部权威判断不得在此复制 |
| gesture-runtime/.../GestureValidationTypes.kt | ValidatedGestureRequest、ApprovedGestureCommand、内部执行器 | 保留私有构造及唯一校验发行边界 |
| gesture-runtime/.../GestureCommand.kt | 防御性不可变路径快照、唯一命令、可视化端口 | 保留同源命令，去业务执行上下文类型依赖 |
| gesture-runtime/.../GestureExecutionPort.kt | 平台 SPI、canDispatch、实际派发通知 | 保留内部 SPI，禁止业务直接调用；强化授权与物理派发原子边界 |
| gesture-runtime/.../GestureExecutionCoordinator.kt | 第 19–47 行依赖 TaskScheduler、TaskCoordinator、BusinessCycleOrigin；第 99–103 行捕获业务周期；第 231–246 行使用业务调度器；第 277–338 行派发及 withCurrentLease；第 581 行页面切换；第 786–827 行取消后排空监视；第 895–912 行租约/代次/窗口判定 | 重建手势执行协调：仅拥有物理队列、活动命令、计时、取消、回执、未知结果排空；外部授权守卫负责精确权威校验与原子执行，不移除保护 |
| gesture-runtime/.../GestureRuntimeFactory.kt | 工厂参数含 TaskScheduler、TaskCoordinator、窗口匹配、Activity、运行/页面代次、诊断周期 | 重新建立仅含平台执行、可视化、手势计时、外部授权守卫的组装合同 |
| gesture-android/.../AndroidGestureDispatcher.kt | 第 16–19 行依赖 InputOriginClassifier、RunMode、TargetAppReadinessController/Status；第 85–102 行校准包名与 READY 裁决/诊断；第 114–129 行动作账本注册结算；第 160–167、238–251 行实际段派发及 guard；第 180–205 行连续指针释放 | 重建纯 Android 派发与回调；外部提供有效授权/目标验证及消费派发事实；保留连续指针释放、失败/取消事实及逐段安全边界 |
| gesture-android/.../AndroidGesturePathFactory.kt | Android Path 转换 | 保留，复核统一同源渲染 |
| gesture-android/.../AndroidGestureVisualizer.kt | GestureCommand → overlay 生命周期 | 保留可视化职责及回执映射 |
| gesture-android/.../GestureTrailOverlay.kt | WindowManager/Handler/动画/视图、移除和资源释放 | 保留候选；完整线程、权限、阻塞及资源清理行为尚待核实 |

## 3. 目录外迁移及禁止迁移
PP-DEV core/src/main/kotlin/com/freedom/core/accessibility/gesture/：
- GestureTimeDistributionPolicy.kt：独立概率采样；保留参数及失败语义。
- GestureCoordinateRegion.kt、GestureDynamicsContracts.kt：手势自有坐标及运动类型，迁入独立合同；逐字段验证。
- GesturePolicyPort.kt：旧接口历史占位，源码注明已排除 Gradle source set，不迁移。
core/.../accessibility/api/AccessibilityGateway.kt 同文件混装 WindowRef、DisplayMetricsSnapshot、ScreenRect、节点、导航、GesturePoint、GesturePathCommand、GestureStrokeSpec、GestureFeedbackIntent、GestureDispatchPurpose、GestureSpec、GestureCompletion、GestureResultListener、ActionDispatchFact、GestureSubmission 等。只提取手势实际需要的类型/语义；不搬运 AccessibilityGateway、节点树、导航事务或业务窗口所有权。物理坐标类型归属需纳入 Main 批准的依赖合同。
PP-DEV gesture-core/build.gradle.kts 明确 api(project(":core"))，不能直接复制其依赖链。
目录外已从树定位但未完整核验：GestureChoreographyRunner（业务编排）、MomoGesturePageReadinessInspector（页面就绪）、MomoFeedGestureController、MomoAlbumGesturePermit、AccountBrowseGesturePortAdapter、GestureCalibrationController/Host、GestureCalibrationUiController、GestureTuning、MomoGesturePolicySettingsProvider、GestureSettingsRepository、SharedPreferencesGestureSettingsRepository、AndroidGestureCalibrationHost/PresentationAdapter。不得整文件搬入手势能力；逐方法确认业务/设置/UI/校准接口调用与旧策略参数映射。校准页面和配置持久化属于外部调用者；算法校准能力可以复用统一手势入口。

## 4. 独立模块建议合同（候选，不代表已冻结架构）
- 外部只调用 submit(物理动作请求, 不透明授权上下文, 结果监听) / cancel(请求ID)；必要的整体失效/释放由宿主生命周期入口触发，不暴露内部执行器。名称为建议，非已实现。
- 物理输入：请求 ID、动作种类、目标安全区域、坐标/显示快照、轨迹及时间配置；不包含业务名称、Activity、TaskLease、RunMode 或诊断对象。
- 授权所有者提供无业务类型泄漏的强制守卫，负责精确授权及目标新鲜性判断，并在同一原子边界内调用实际派发。禁止默认允许、缺失守卫自动放行或仅检查后异步派发。排队、等待、显示、连续段等阶段按 04 复核；失效时按规则停止，必要的物理指针释放单独保证安全。
- 模块拥有且仅拥有命令校验、手势 FIFO、活动手势、回执去重、手势内部延时/超时、可视化资源及平台回调；不持有任务租约、页面/运行代次权威状态，不调用业务恢复。
- 未派发、尝试/接纳、完成、取消、异常、超时未知须区分。回执供外部业务或观测消费；手势成功不代表业务成功；不盲目重发。
- 手势实现不直接依赖业务/观测/页面识别/任务调度/配置持久化。Android SDK 仅在平台适配；核心算法使用 Kotlin/JVM。
- 保留原始算法、默认参数、时间节律及所有必要安全保护；不得借迁移改算法或降低安全。

## 5. 未完成及施工准入
Main 基线的递归目录仅含规范/审计文档，无生产模块、根 Gradle 工程、测试、CI 或唯一架构检测入口；未发现已批准的新工程目录/依赖基准文件。依据 00 与 15，不能直接复制旧四个 Gradle 模块或擅自建立整套工程目录。用户本次已授权独立手势系统迁移，但精确新工程基准及外部统一授权宿主合同尚未在 Main 固化。
须完成：
1. 对所有目录外调用者、构建/sourceSets、状态读写、全部方法分支及测试进行正反向语义核验，确认原策略参数、手势支持类型与测试保护映射；当前证据不能冒充全仓深度审计完成。
2. 确定 Main 独立模块真实目录、依赖方向及外部授权/物理派发接缝；建立唯一检测器、B04/A06 等适用测试登记、治理四件套，并落实原测试等效保护。
3. 在获准的新工程边界内迁移生产代码，执行算法回归、编译、架构检测、拒绝未授权/旧授权、队列取消、可视化失败、连续段释放、未知回执与迟到回调、服务销毁及真机验收。验证独立模块删除后仅需移除外部调用/装配，不破坏无关模块。缺少工程构建或真机证据不得判 PASS。
本次仅审计文档；未迁移生产代码、未执行编译/测试、未修改 PP-DEV、未改规范，不继承旧验收结论。

---

# 第一批补充审计：迁移、剥离、禁止迁移、测试清单

源 HEAD：b61a5b7eed16bdbefa381ceb5146ae64a2ac4412（递归树未截断，1126 个条目，前次核定 476 个生产 Kotlin/Java 文件）；目标审计起点 34eb74c4957aba7374625fc961ccd9a678b172df。本批只读 PP-DEV，Main 仅更新本报告。用户已批准独立根目录 gesture/，子目录 api/、algorithm/、execution/、android/。不反向设计未来调用方，不等待未来模块接口，不复制旧四个 Gradle 子项目。必要的统一执行安全保护须保留，尚未建设的外部权威/宿主不得模拟成真实已接入。原第5节“必须预先冻结未来接口”表述以本节为准：只需要手势自身最小输入、输出与安全执行接缝；未批准其他模块建设。

## A. 迁移清单（已知源文件闭合映射）

旧 gesture/ 中 20 个生产 Kotlin 文件全部纳入以下裁决（4 core + 3 api + 9 runtime + 4 android），全部是源对象，不等同最终文件数量；采用单一职责的最小文件结构。文件短名在旧 gesture/ 内唯一，前文已有所属子模块。
 
| 源文件 | 目标职责目录 | 处置 |
|---|---|---|
| GestureGeometryPolicy.kt | algorithm | 保留原几何、安全区、时间参数化算法和常量 |
| GestureDynamicsPolicy.kt | algorithm | 保留运动学、轨迹、时间采样、惯性估计；保留平台限制 |
| HorizontalSwipeConfig.kt | algorithm | 保留所有配置字段、默认值、边界判断 |
| HorizontalSwipePolicy.kt | algorithm | 保留计算和校验 |
| GestureIntent.kt | api | 只保留物理请求类型及必要坐标快照；剥离业务上下文 |
| GestureTypes.kt | api | 物理类型、结果、派发事实、监听；业务访问回执所有权外置 |
| GestureApi.kt | api | 最小被动调用和取消、结果接口；不复制捕获业务上下文 |
| GesturePolicyManager.kt | algorithm/execution | 保留有效算法选择、配置校验及每请求快照；业务标签不再是选择依据 |
| GestureCommandCompiler.kt | execution | 保留唯一命令编译及输入输出安全；去业务语义 |
| GesturePolicyValidator.kt | execution | 保留坐标、轨迹、速度、连续段、时长等保护 |
| GestureValidationTypes.kt | execution | 保留内部审批强类型；禁止绕过 |
| GestureCommand.kt | execution | 不可变同源命令、可视化合同；剥离业务执行上下文 |
| GestureExecutionPort.kt | execution | 内部平台端口，不对普通调用方暴露 |
| GesturePolicyPipeline.kt | execution | 保留验证、计算、审批、执行流；剥离业务 captureContext 和诊断 |
| GestureExecutionCoordinator.kt | execution | 仅手势队列、手势计时、取消/超时/排空/回执；重建独立实现 |
| GestureRuntimeFactory.kt | execution | 如必要仅保留最小组装；不得复制业务组件构造器 |
| AndroidGestureDispatcher.kt | android | 仅 Android Path/Stroke/dispatchGesture、连续段、必要释放、真实回调；剥离业务职责 |
| AndroidGesturePathFactory.kt | android | 保留唯一 Path 转换 |
| AndroidGestureVisualizer.kt | android | 保留同源展示及状态变化 |
| GestureTrailOverlay.kt | android | 保留绘制、非交互覆盖层、线程同步、资源清理；验证超时竞态 |

目录外已确认须提取的对象：

| 源路径或唯一文件名 | 必须提取 | 不提取 |
|---|---|---|
| core/.../gesture/GestureTimeDistributionPolicy.kt | 全部概率分布 Profile、Kind、采样和有效性 | 业务宏观停顿流程 |
| core/.../gesture/GestureCoordinateRegion.kt | 不可变坐标域及有限值、边界判断 | 无 |
| core/.../gesture/GestureDynamicsContracts.kt | 6轨迹、3速度曲线、2运动模式、方向/暂停/随机化/触点/延迟/能力报告等全部有效合同 | 不把不可支持字段当成平台可注入能力 |
| core/.../api/AccessibilityGateway.kt | ScreenRect、DisplayMetricsSnapshot 所需物理字段；GesturePoint、GesturePathCommand、GestureStrokeSpec、GestureSpec、GestureCompletion、GestureResultListener、GestureSubmission、ActionDispatchFact 的手势事实语义 | WindowRef 的 Activity/业务归属、节点树、输入、全局返回、导航事务；GestureFeedbackIntent、GestureDispatchPurpose 中业务用途不得控制底层授权 |
| app/.../adapters/android/gestures/GestureTuning.kt | evaluateSamples、percentile、invalidResult 的数值计算；fallbackFrequencyHz 中纯数值计算；算法相关常量 | Context、Build/WindowManager 获取与 scopeKey、存储、格式化展示、UI 文字；Android 环境读取若确有必要只由平台层提供数值 |
| app/.../application/ports/GestureCalibrationPresentationPort.kt | GestureCalibrationResult 的数值结果字段、MIN_POINTS_PER_TRIAL=5 作为采样算法门槛 | 展示端口、广播动作/Extras、校准流程常量由调用者持有 |
| app/.../adapters/social/momo/MomoFeedGestureController.kt | MomoFeedGesturePolicyDefaults 中物理参数作为已知配置值记录，不复制业务配置所有者 | 节点/Feed 目标选取、列表快照、读取业务偏好 |
| app/.../adapters/android/gestures/MomoGesturePolicySettingsProvider.kt | 记录实际启用的参数组合，与通用默认值区分；保留底层表达能力 | Context、Repository、Momo 配置提供者及业务专属默认启用规则 |

参数原值凭据（不要混为底层统一默认）：
- HorizontalSwipeConfig：verticalJitterRange=48f、minSwipeDistance=260f、min/maxSpeed=0.65/1.75 px/ms、min/maxCurveOffset=18/75、segments=3、microJitterPx=3.5；合法段数1..128；原算法时长120..1200ms。
- 通用运动参数：最大速度8000、初始/末端速度0、加减速度5000，默认 duration-driven；停顿和前置延时默认关闭；6轨迹、3速度曲线、sampleCount=120。参数完整值以固定 SHA 的 GestureDynamicsContracts.kt 为准，不用本摘要替换源字段。
- Momo 实际配置：duration 默认620ms、范围350..1200ms、曲线比0.012/max0.04、微扰开关 true、幅度1.2、采样32/100；速度220/140、加减速20000，两个运动模式候选；停顿概率0.05、进度0.40、85ms，分布55..145ms，前置等待150..1200ms。以上是旧调用方配置，不强制成为所有底层请求默认值。
- 校准：有效试验至少3、间隔至少12、每轨迹至少5个点、有效间隔1..250ms、P50/P85、每周期4个样本、安全系数0.80、推荐范围0.5..10Hz。旧平台估算：旧 SDK 路径100ms；否则1000/刷新率，默认60Hz。校准动作原时长700ms；350ms间隔、4轮和20秒总超时属于校准流程而非手势底层自主执行。
- 原物理请求仅 Tap、DoubleTap、VerticalSwipe、FeedSwipe、DirectionalSwipe、ImagePagingSwipe、CalibrationSwipe。LONG_PRESS/DRAG/CUSTOM 是 GestureKind 标签，未见对应独立公开意图。不得宣称已实现；本批不扩展算法功能。压力/面积/工具类型不可经 AccessibilityService 注入，惯性仅估计，多指非既有能力。

## B. 剥离清单（按符号和责任）

1. GestureIntent.GestureExecutionContext：移除 TaskLease、runGeneration 的业务所有权、WindowRef 的 Activity/业务身份；保留物理坐标快照、动作请求唯一 ID、外部提供的新鲜性/安全校验所需最小接缝。不复制业务类型。
2. GestureTypes.GestureTerminalReceipt：业务访问当前性外置；手势内部每命令终态恰一次，不得因此取消真实回执。
3. GestureApi.captureContext、Pipeline.captureContext/validateExecutionContext：移除主动查询租约、运行/页面权威代次与 READY；保留坐标输入验证、物理上下文有效性、拒绝失效请求。execute/cancel 保持被动。
4. PolicyManager：去 Feed/Image/Calibration 的业务标签耦合与旧 Provider 依赖；保留原配置及对应有效算法，不改变参数或随机采样顺序来迎合新调用者。
5. Compiler/Validator：去 targetWindow.packageName 等业务身份字段判定；保留物理显示区域、坐标、不可变、连续触点、速度/时长、安全区、非法输入拒绝。不得让外部直接构造绕过审批的命令。
6. Coordinator：去 TaskScheduler、TaskCoordinator、TaskLease、BusinessCycleOrigin、captureCycleOrigin/onCycleDiagnostic/onDiagnostic、currentRunGeneration/currentPageGeneration 的权威所有、页面转场业务判断。手势延迟、超时、FIFO、活动槽、排空、取消、结果恰一次仍属手势系统；计时使用独立计时能力，不迁移业务调度器。旧 withCurrentLease 的原子安全语义必须保留给外部实际授权边界；无有效安全条件不得真实派发，不设计未来业务租约实现。
7. Factory：删除旧运行、页面、任务和诊断组装参数，不提前为未来组件建空壳；必要的外部安全能力只是被动接缝。
8. Dispatcher：删除 InputOriginClassifier 注册/结算/拒绝动作账本；删除 RunMode、TargetAppReadinessController/Status、targetPackage/activityClass/currentWindowGeneration/activeWindowId、inspectAutonomousDispatchReadiness/inspectBoundAutonomousDispatchReadiness 与校准包名门禁的业务判定。仅提供物理派发尝试/接纳/完成/取消等事实。必须保留真正平台派发前及连续段的安全校验、异常释放已按下指针、真实回调，禁止任何绕过唯一通道。
9. GestureTrailOverlay：保留命令ID隔离、非触控覆盖层、动画停止、removeOnMainThread、clear、有限主线程等待（旧1000ms）；不得将显示失败当成功。超时后迟到任务/旧回调不得覆盖新命令；下一批须实测。旧 overlay 使用 object 全局状态，迁移时收敛为独立手势实例生命周期，不引入另一个业务状态所有者。
10. GestureTuning：计算独立，外部负责采集样本和保存结果；不得在无请求时主动采集、开启 UI 或自动运行校准。

## C. 禁止迁移清单（不等于删除 PP-DEV）

- 旧业务调用者：GestureChoreographyRunner、AccountBrowseGesturePort、AccountBrowseGesturePortAdapter、AccountBrowseScrollExecutor、MomoFeedGestureController、MomoProfileScrollPolicy、MomoAlbumGesturePermit、MomoGesturePageReadinessInspector、DetailDwellScrollPolicy、DynamicFeedRecoveryStartupScrollPolicy、DynamicTabStartupScrollPolicy、MomoProfileTransactionTiming；仅 A 表明确的数值配置可提取。ChoreographyRunner 的 requestFactory/pre/postcondition/阶段超时/多请求编排是调用者事务，不是单一手势执行；共享时间采样器保留。
- 校准调用方：GestureCalibrationController、GestureCalibrationHost、AndroidGestureCalibrationHost、AndroidGestureCalibrationPresentationAdapter、GestureCalibrationUiController、GestureCalibrationPresentationPort 的 UI/广播部分、GestureSettingsRepository、SharedPreferencesGestureSettingsRepository、MomoGesturePolicySettingsProvider；不整体复制。校准 UI 的 MotionEvent 时间戳采集和会话组织属于调用者。
- 外部统一授权和观测：AndroidAccessibilityGateway/AccessibilityGateway 整文件、InputOriginClassifier、TouchInteractionMonitor、TaskCoordinator、TaskScheduler、RunMode、TargetAppReadinessController、业务日志/诊断/导出、页面识别与服务生命周期。不得为了迁移引入这些依赖；Android Service 由未来宿主提供，手势层不自行创建/启动服务。
- 遗留：GesturePolicyPort.kt 是排除在 sourceSet 外的历史空占位；不迁移。旧四模块 Gradle、Manifest、旧架构 Python 路径规则、旧 CI/测试目录及历史审计结论不整体复制。Main 独立工程准入规则按自身架构建立。
- 反向链已核对：AndroidAccessibilityGateway 第460–478行负责授权包装及派发委托；第490行起处理 READY。InputOriginClassifier 第231/300/614行负责物理动作账本注册/结算/拒绝，后续事件归因/导航归属均为外部观测能力。AccountBrowseScrollExecutor 生成意图并提供业务阅读间隔，不是轨迹计算。MomoProfileScrollPolicy 根据页面结构/资源ID选取区域，不是通用几何计算。历史 HTA SOURCE-COVERAGE 基线30616947并非本次HEAD，明确有调用者待核；历史 BIR HOST SYMBOL INDEX 只可定位 MomoSocialAdapter、AiReplyObservationRuntime 的 GestureApi 调用线索，不冒充当前全量反向证据。

## D. 测试清单及验证要求

以下原专属测试用例按固定 SHA 源码 @Test 逐项登记，共 121 项（登记用例名称及位置不等于已经逐断言证明迁移等效）。Main 15 分片 B04/A06 及适用 A01/A02/A03/A05/A10 的保护职责需建立；不复制旧测试夹具中的业务运行组件。所有有效原算法/物理执行断言须保留或证明等效更强，未来外部业务保护另行承接，不能注销。

### GestureDynamicsPolicyTest.kt（25 个 @Test）
源路径：`gesture/gesture-core/src/test/kotlin/com/freedom/core/accessibility/gesture/GestureDynamicsPolicyTest.kt`，blob `41e3ce9bff2fb14ff093acef54a5c88f8b2f69c6`。

| 行 | 原用例 | 迁移归属 |
|---:|---|---|
| 16 | trajectoryFamiliesProduceBoundedContinuousPlans | B04 保留原手势保护，改新独立类型/夹具 |
| 58 | infeasibleKinematicConstraintsAreRejected | B04 保留原手势保护，改新独立类型/夹具 |
| 84 | axisConstraintRejectsIncompatibleDirection | B04 保留原手势保护，改新独立类型/夹具 |
| 87 | kinematicModeHonorsStartPeakReleaseAndAccelerationConstraints | B04 保留原手势保护，改新独立类型/夹具 |
| 90 | failedPauseDistributionRejectsTheSwipeInsteadOfFallingBackToFixedDuration | B04 保留原手势保护，改新独立类型/夹具 |
| 93 | touchProfileIsValidatedButAccessibilityCapabilityRemainsExplicitlyUnsupported | B04 保留原手势保护，改新独立类型/夹具 |
| 185 | allSixImportedTrajectoryFamiliesProduceContinuousSafePaths | B04 保留原手势保护，改新独立类型/夹具 |
| 209 | durationDrivenVelocityCurvesAlwaysReserveDistinctTerminalStrokeSegments | B04 保留原手势保护，改新独立类型/夹具 |
| 240 | swipePlanRejectionReportsItsSpecificGeometryPrecondition | B04 保留原手势保护，改新独立类型/夹具 |
| 259 | fixedAndLeftBiasedBezierControlsMatchImportedExampleOffsets | B04 保留原手势保护，改新独立类型/夹具 |
| 306 | tremorFamiliesRetainBezierBaselineWhenOscillationIsDisabled | B04 保留原手势保护，改新独立类型/夹具 |
| 338 | horizontalAndArbitraryDirectionAreSupported | B04 保留原手势保护，改新独立类型/夹具 |
| 355 | directionOffsetAndPathRotationComposeIntoTheFinalTravelAngle | B04 保留原手势保护，改新独立类型/夹具 |
| 377 | runtimeKinematicProfileFindsFeasiblePeakBelowConfiguredMaximumVelocity | B04 保留原手势保护，改新独立类型/夹具 |
| 409 | runtimeKinematicProfileWithRandomizedStartupScrollDurationCompilesAcrossTrajectoryFamilies | B04 保留原手势保护，改新独立类型/夹具 |
| 454 | impossibleKinematicConstraintsAreRejected | B04 保留原手势保护，改新独立类型/夹具 |
| 473 | pauseIsRepresentedAsAStationaryContinuationInsideTheSameStrokeChain | B04 保留原手势保护，改新独立类型/夹具 |
| 504 | sharedTimeDistributionSamplesOnlyInsideConfiguredBounds | B04 保留原手势保护，改新独立类型/夹具 |
| 529 | impossibleDistributionCenterIsRejectedInsteadOfClamped | B04 保留原手势保护，改新独立类型/夹具 |
| 542 | defaultSettingsDoNotSilentlyEnablePreDispatchDelay | B04 保留原手势保护，改新独立类型/夹具 |
| 547 | logNormalDelayIsClampedAndCanBeDisabled | B04 保留原手势保护，改新独立类型/夹具 |
| 560 | ordinarySwipesIndependentlyVaryStartEndDistanceAngleCurveAndSpeed | B04 保留原手势保护，改新独立类型/夹具 |
| 597 | deterministicProfilePreservesExactGeometryAndTiming | B04 保留原手势保护，改新独立类型/夹具 |
| 621 | sharedTimeDistributionReturnsOnlyValuesWithinTheConfiguredWindow | B04 保留原手势保护，改新独立类型/夹具 |
| 639 | postReleaseInertiaIsEstimatedButNotClaimedAsPlatformControllable | B04 保留原手势保护，改新独立类型/夹具 |

### GestureGeometryPolicyTest.kt（15 个 @Test）
源路径：`gesture/gesture-core/src/test/kotlin/com/freedom/core/accessibility/gesture/GestureGeometryPolicyTest.kt`，blob `b421ee8b344e6692b4cec2d76f227d16d27e1904`。

| 行 | 原用例 | 迁移归属 |
|---:|---|---|
| 15 | safeTapSamplingStaysInsideTheVerifiedIntersection | B04 保留原手势保护，改新独立类型/夹具 |
| 45 | verticalSwipeStaysBoundedAndKeepsOneContinuousFivePhaseStroke | B04 保留原手势保护，改新独立类型/夹具 |
| 90 | safeDisplayBoundsReserveConservativeSystemEdgeBands | B04 保留原手势保护，改新独立类型/夹具 |
| 93 | tapStrokeRejectsPointsOutsideTheInwardSafeRegion | B04 保留原手势保护，改新独立类型/夹具 |
| 122 | truncatedGaussianOffsetIsCenteredBoundedAndHasNormalDispersion | B04 保留原手势保护，改新独立类型/夹具 |
| 141 | tapPointIsSampledInsideTheSafeIntersectionRatherThanAtTheCenter | B04 保留原手势保护，改新独立类型/夹具 |
| 161 | tapPointIsRejectedWhenSafeIntersectionIsEmpty | B04 保留原手势保护，改新独立类型/夹具 |
| 173 | tapStrokeRemainsInsideTheSafeTarget | B04 保留原手势保护，改新独立类型/夹具 |
| 188 | bottomAlignedTapSamplingAlwaysProducesAStrokeInsideTheSameSafeRegion | B04 保留原手势保护，改新独立类型/夹具 |
| 207 | verticalSwipeIsBoundedAndUsesCubicBezierSegments | B04 保留原手势保护，改新独立类型/夹具 |
| 239 | verticalSwipeUsesOneContinuousFivePhasePointerWithAccelerationAndDeceleration | B04 保留原手势保护，改新独立类型/夹具 |
| 272 | verticalSwipeDistanceUsesBoundedSevenPointFivePercentVariation | B04 保留原手势保护，改新独立类型/夹具 |
| 289 | allSwipeStartsUseBoundedGaussianPerturbationAroundViewportBaselines | B04 保留原手势保护，改新独立类型/夹具 |
| 304 | swipeStartAndEndVaryAcrossPlans | B04 保留原手势保护，改新独立类型/夹具 |
| 324 | sampledFeedCurveIsConvertedToCubicSegments | B04 保留原手势保护，改新独立类型/夹具 |

### HorizontalSwipePolicyTest.kt（3 个 @Test）
源路径：`gesture/gesture-core/src/test/kotlin/com/freedom/core/accessibility/gesture/HorizontalSwipePolicyTest.kt`，blob `7082e3cb02cfdb29e8fe44b36f045a046930f14b`。

| 行 | 原用例 | 迁移归属 |
|---:|---|---|
| 12 | bothDirectionsStayBoundedAndMeetMinimumDistance | B04 保留原手势保护，改新独立类型/夹具 |
| 38 | invalidConfigurationIsRejectedWithoutFallbackGeometry | B04 保留原手势保护，改新独立类型/夹具 |
| 66 | seededHorizontalGeometryIsRepeatable | B04 保留原手势保护，改新独立类型/夹具 |

### GestureRuntimeProtectionTest.kt（78 个 @Test）
源路径：`gesture/gesture-runtime/src/test/kotlin/com/freedom/application/gesture/GestureRuntimeProtectionTest.kt`，blob `39f711b1d9eadbcda648101c54e9a5c46fac6d16`。

| 行 | 原用例 | 迁移归属 |
|---:|---|---|
| 159 | invalidIntentIsRejectedWithoutCallingExecutor | B04 保留原手势保护，改新独立类型/夹具 |
| 162 | validatorRejectsBezierControlPointOutsideCompiledSafeRegion | B04 保留原手势保护，改新独立类型/夹具 |
| 165 | requestIsRejectedWhenDisplayRotationChangesAfterCoordinateCapture | B04 保留原手势保护，改新独立类型/夹具 |
| 168 | capturedGestureContextRetainsTheCurrentTaskLeaseAndRejectsAfterTransfer | B04/A06 保留手势失效、拒绝/回执、排空保护，以无业务类型的宿主测试替代；真实业务授权/页面所有权断言由未来外部职责承接 |
| 308 | rejectsWhenDisplayCoordinateSnapshotChangedAfterRequestValidation | B04 保留原手势保护，改新独立类型/夹具 |
| 311 | rejectsWhenLiveDisplayMetricsCannotBeRead | B04 保留原手势保护，改新独立类型/夹具 |
| 378 | visualizationMustBeReadyBeforeDispatch | B04 保留原手势保护，改新独立类型/夹具 |
| 381 | exactCommandIsShownBeforeDispatchAndCompletionIsReported | B04 保留原手势保护，改新独立类型/夹具 |
| 384 | concurrentGesturesAreDispatchedInFifoOrder | B04 保留原手势保护，改新独立类型/夹具 |
| 387 | queuedGestureIsRejectedWhenItsTaskLeaseIsTransferredBeforeDispatch | B04/A06 保留手势失效、拒绝/回执、排空保护，以无业务类型的宿主测试替代；真实业务授权/页面所有权断言由未来外部职责承接 |
| 390 | queuedGestureCanBeCancelledWithoutAffectingActiveGesture | B04 保留原手势保护，改新独立类型/夹具 |
| 393 | drainWatchdogDoesNotReleaseSerialSlotUntilLatePlatformCallbackArrives | B04 保留原手势保护，改新独立类型/夹具 |
| 396 | platformCallbackDuringTimeoutNotificationCannotReleaseSlotEarly | B04 保留原手势保护，改新独立类型/夹具 |
| 399 | pendingQueueHasABoundedCapacity | B04 保留原手势保护，改新独立类型/夹具 |
| 402 | pageTransitionCancelsQueuedCommandsFromTheOldGeneration | B04/A06 保留手势失效、拒绝/回执、排空保护，以无业务类型的宿主测试替代；真实业务授权/页面所有权断言由未来外部职责承接 |
| 405 | queuedDispatcherDeferralIsReportedAndTheQueueContinues | B04 保留原手势保护，改新独立类型/夹具 |
| 408 | delayedBusinessTargetRevalidationRejectsBeforeDispatchAndReleasesFifo | B04/A06 保留手势失效、拒绝/回执、排空保护，以无业务类型的宿主测试替代；真实业务授权/页面所有权断言由未来外部职责承接 |
| 411 | delayedDispatchRevalidatesLiveContextBeforeSubmittingToAndroid | B04 保留原手势保护，改新独立类型/夹具 |
| 414 | pageTransitionCancelsOldPageBusinessActionButWaitsForPlatformCallback | B04/A06 保留手势失效、拒绝/回执、排空保护，以无业务类型的宿主测试替代；真实业务授权/页面所有权断言由未来外部职责承接 |
| 905 | compilesOnlyAValidatedTapRequestIntoAnImmutableCommand | B04 保留原手势保护，改新独立类型/夹具 |
| 930 | rejectsAlgorithmThatDoesNotSupportTheValidatedIntent | B04 保留原手势保护，改新独立类型/夹具 |
| 952 | swipeGeometryRejectionIncludesVelocityCurveAndSpecificSubreason | B04 保留原手势保护，改新独立类型/夹具 |
| 981 | rejectsPerturbationAlgorithmWhenPolicySettingsDisableIt | B04 保留原手势保护，改新独立类型/夹具 |
| 1020 | platformAttemptContradictingDeferralRetainsSerialSlotUntilRealTerminal | B04 保留原手势保护，改新独立类型/夹具 |
| 1068 | synchronousReadinessDeferralEndsPreviewWithoutDuplicatingCallerResult | B04/A06 保留手势失效、拒绝/回执、排空保护，以无业务类型的宿主测试替代；真实业务授权/页面所有权断言由未来外部职责承接 |
| 1111 | delayedReadinessDeferralEndsPreviewAndNotifiesPreviouslyAcceptedCaller | B04/A06 保留手势失效、拒绝/回执、排空保护，以无业务类型的宿主测试替代；真实业务授权/页面所有权断言由未来外部职责承接 |
| 1166 | cancellationDuringDispatcherReadinessDeferralIsReportedAsCancellation | B04/A06 保留手势失效、拒绝/回执、排空保护，以无业务类型的宿主测试替代；真实业务授权/页面所有权断言由未来外部职责承接 |
| 1214 | preDispatchDelayUsesTheCoordinatorSchedulerAndRetainsTheSerialSlot | B04 保留原手势保护，改新独立类型/夹具 |
| 1245 | dispatchTimestampIsReportedAfterPreDispatchDelayAtThePlatformBoundary | B04 保留原手势保护，改新独立类型/夹具 |
| 1282 | cancellationBeforeDelayedDispatchCancelsTheScheduledTask | B04 保留原手势保护，改新独立类型/夹具 |
| 1308 | outOfDisplayCoordinatesAreRejectedBeforeVisualizationOrDispatch | B04 保留原手势保护，改新独立类型/夹具 |
| 1321 | linearSwipeIsRejectedBeforeVisualizationOrDispatch | B04 保留原手势保护，改新独立类型/夹具 |
| 1346 | collinearCubicSwipeIsRejectedAsAdegenerateStraightLine | B04 保留原手势保护，改新独立类型/夹具 |
| 1375 | dragWithoutBezierSegmentIsRejected | B04 保留原手势保护，改新独立类型/夹具 |
| 1401 | delayedOldGestureCallbackAfterTaskHandoffCannotReclaimUiOrSkipSerialDrain | B04/A06 保留手势失效、拒绝/回执、排空保护，以无业务类型的宿主测试替代；真实业务授权/页面所有权断言由未来外部职责承接 |
| 1470 | unknownHoldDuringPredispatchDelayRejectsStaleCommandBeforeNewRunCanWrite | B04/A06 保留手势失效、拒绝/回执、排空保护，以无业务类型的宿主测试替代；真实业务授权/页面所有权断言由未来外部职责承接 |
| 1527 | queuedCommandIsRevalidatedWhenItReachesTheHead | B04 保留原手势保护，改新独立类型/夹具 |
| 1557 | userPreemptionDefersBusinessCancellationUntilPlatformSettles | B04/A06 保留手势失效、拒绝/回执、排空保护，以无业务类型的宿主测试替代；真实业务授权/页面所有权断言由未来外部职责承接 |
| 1597 | expectedNavigationPageTransitionPreservesPlatformCompletionSignal | B04/A06 保留手势失效、拒绝/回执、排空保护，以无业务类型的宿主测试替代；真实业务授权/页面所有权断言由未来外部职责承接 |
| 1637 | pageTransitionDuringVisualizationPreventsDispatchOfStaleCommand | B04/A06 保留手势失效、拒绝/回执、排空保护，以无业务类型的宿主测试替代；真实业务授权/页面所有权断言由未来外部职责承接 |
| 1677 | listenerCanSubmitNextGestureAfterPlatformTerminalCallback | B04 保留原手势保护，改新独立类型/夹具 |
| 1697 | cancellationRequestWaitsForPlatformCompletedCallbackAndReportsBothResults | B04 保留原手势保护，改新独立类型/夹具 |
| 1727 | cancellationDuringVisualizationWaitsForShowToReturnBeforeStartingNextQueuedGesture | B04 保留原手势保护，改新独立类型/夹具 |
| 1781 | preemptionDuringVisualizationPreventsPlatformDispatch | B04 保留原手势保护，改新独立类型/夹具 |
| 1818 | runGenerationChangeDuringVisualizationPreventsDispatchOfOldRunCommand | B04/A06 保留手势失效、拒绝/回执、排空保护，以无业务类型的宿主测试替代；真实业务授权/页面所有权断言由未来外部职责承接 |
| 1855 | cancellationIsReportedWithCommandIdentityAndTerminalStatus | B04 保留原手势保护，改新独立类型/夹具 |
| 1960 | feedSwipeSelectsCompatibleAlgorithmPerRequest | B04 保留原手势保护，改新独立类型/夹具 |
| 1979 | disabledMicroPerturbationOnlyAllowsBaseBezierAlgorithm | B04 保留原手势保护，改新独立类型/夹具 |
| 2000 | invalidRuntimePolicySettingsRejectFeedSwipe | B04 保留原手势保护，改新独立类型/夹具 |
| 2016 | curveOffsetMustNotExceedItsConfiguredMaximum | B04 保留原手势保护，改新独立类型/夹具 |
| 2032 | feedSwipeSettingsAreReloadedForEveryRequest | B04 保留原手势保护，改新独立类型/夹具 |
| 2056 | frequencyAboveTheSupportedPolicyRangeIsRejected | B04 保留原手势保护，改新独立类型/夹具 |
| 2071 | settingsProviderFailureRejectsFeedSwipeWithoutFallback | B04 保留原手势保护，改新独立类型/夹具 |
| 2083 | motionModeIsSelectedPerRequestWhenMultipleProfilesAreConfigured | B04 保留原手势保护，改新独立类型/夹具 |
| 2109 | calibrationSwipeRetainsDeterministicProfileWithoutPauseOrDispatchDelay | B04 保留原手势保护，改新独立类型/夹具 |
| 2140 | durationDrivenVelocityCurveIsSelectedPerRequest | B04 保留原手势保护，改新独立类型/夹具 |
| 2160 | tapUsesTheConfiguredBoundedPreDispatchDelayAndDefaultRemainsImmediate | B04 保留原手势保护，改新独立类型/夹具 |
| 2184 | policyManagerMapsNonFeedGestureKindsToCompatibleAlgorithms | B04 保留原手势保护，改新独立类型/夹具 |
| 2218 | tapIntentIsCompiledToOneBoundedTapPathBeforeExecution | B04 保留原手势保护，改新独立类型/夹具 |
| 2252 | tapAndDoubleTapPreserveTheirFeedbackIntentAcrossGeometryCompilation | B04 保留原手势保护，改新独立类型/夹具 |
| 2286 | verticalSwipeIntentIsCompiledToBezierPath | B04 保留原手势保护，改新独立类型/夹具 |
| 2322 | feedSwipeIntentIsCompiledInsidePipeline | B04 保留原手势保护，改新独立类型/夹具 |
| 2353 | directionalSwipeUsesTheSameRuntimeCompilerAndEnforcesAxisSemantics | B04 保留原手势保护，改新独立类型/夹具 |
| 2380 | imagePagingUsesIndependentPolicyAndExistingApprovalForBothDirections | B04 保留原手势保护，改新独立类型/夹具 |
| 2420 | pauseProfileCompilesToAStationaryContinuousStrokeAndPassesValidation | B04 保留原手势保护，改新独立类型/夹具 |
| 2475 | calibrationSwipeUsesSamePipelineAndRetainsCalibrationPurpose | B04 保留原手势保护，改新独立类型/夹具 |
| 2494 | tapInsideConservativeSystemEdgeGuardIsRejectedBeforeExecution | B04 保留原手势保护，改新独立类型/夹具 |
| 2514 | validatorRequiresTheCompleteFivePhaseMovementProfile | B04 保留原手势保护，改新独立类型/夹具 |
| 2544 | pipelineForwardsCancellationToTheSerialExecutor | B04 保留原手势保护，改新独立类型/夹具 |
| 2554 | captureContextBindsTheExpectedWindowAndCurrentCoordinateSnapshot | B04/A06 保留手势失效、拒绝/回执、排空保护，以无业务类型的宿主测试替代；真实业务授权/页面所有权断言由未来外部职责承接 |
| 2572 | compilerRechecksTheDisplaySnapshotAndDoesNotSubmitAnOutdatedCommand | B04 保留原手势保护，改新独立类型/夹具 |
| 2608 | requestIsRejectedWhenRunGenerationChangesAfterCoordinateCapture | B04/A06 保留手势失效、拒绝/回执、排空保护，以无业务类型的宿主测试替代；真实业务授权/页面所有权断言由未来外部职责承接 |
| 2641 | tasklessGestureContextCannotBypassOwnershipAcquiredAfterCapture | B04/A06 保留手势失效、拒绝/回执、排空保护，以无业务类型的宿主测试替代；真实业务授权/页面所有权断言由未来外部职责承接 |
| 2674 | compiledGestureCommandDefensivelyFreezesPathLists | B04 保留原手势保护，改新独立类型/夹具 |
| 2702 | rawRequestsMustPassSemanticValidationBeforeCompilation | B04 保留原手势保护，改新独立类型/夹具 |
| 2719 | semanticallyValidRequestReceivesRuntimeOnlyValidatedType | B04 保留原手势保护，改新独立类型/夹具 |
| 2738 | approvalResultIsIssuedOnlyAfterFullGeometryValidation | B04 保留原手势保护，改新独立类型/夹具 |
| 2780 | serialTapRequestsPreserveExactPayloadAndCompletionOrder | B04 保留原手势保护，改新独立类型/夹具 |

### 专属测试之外的保护
- BusinessGestureChoreographyProtectionTest.kt：12 个 @Test，覆盖顺序/步骤间等待/取消/拒绝/前后条件/超时/新鲜请求/同步回调重入；属于调用者编排，不作为手势底层新增功能；底层继续保护独立执行的顺序、取消、回执和重入边界。
- tools/architecture/verify_gesture_behavior_results.py：13 个 core + 12 个 runtime 强制用例，总计25；缺报告、NO-SOURCE、缺用例、重复、失败、跳过均阻断。新工程按新目录重新实现唯一检测入口及对应等效强制用例，不能直接搬旧路径。
- tools/architecture/test_gesture_safety.py：旧业务调用者、唯一API、唯一Android派发、不可绕过审批、FIFO、同源可视化、几何及时序、连续指针释放、禁止节点Action/全局BACK等混合检查。新检测保留适用能力和安全属性；旧业务文件名、旧路径字符串和历史架构假设不得继承。未来业务调用方保护另归相应职责。
- 补齐独立校准数值测试：有效/不足试验、重复乱序时间戳、非法间隔、百分位、推荐范围及平台估算数值；缺失字段/非法配置拒绝。
- 补齐平台及组合保护：缺失宿主/授权/可视化拒绝，最终调用边界原子性、连续段中撤销与指针释放、显示旋转/坐标过期、真实派发拒绝/异常/未知、超时不提前释放未知活动槽、迟到回调不污染新命令、服务销毁和 overlay 权限/线程/资源清理、双击同源与命令唯一。物理真机验收单列。
- A01/A02/A06：gesture 不依赖任何业务/页面/观测/持久化/旧core/任务调度器；只有合法统一执行入口，未批准命令不可达派发；无主动业务事务，无兼容入口，无旁路；目录删除反证只涉及手势模块及外部接线，不能误称全应用已经实现。
- 工程：真实 JVM/Android 构建和测试报告、必要 CI、源码反向扫描；本批未执行测试或构建，也不宣称通过。

## E. 本批完成范围与剩余证据

四张工作清单已落地，20个旧 gesture/ 生产文件全部作出迁移裁决，补查目录外校准、配置、手势语义、窗口网关、动作归因及测试。当前接口只支持单文件读取，代码搜索覆盖默认分支而非指定 PP-DEV；虽已读取固定分支完整目录树、定向源码和历史索引，但未逐一取得全部476个生产文件正文、所有外部反向调用位置、混合测试的完整断言映射，也未核验每一条 Gradle/Manifest 接线。不得把清单的已知对象闭合冒充全仓无遗漏证明。状态：四表已建立，反向完备性及等效断言仍 PENDING，第一批整体 BLOCKED；不追加新的设计阶段。剩余证据必须在本批闭合或明确得到用户接受的有限审计范围后再进入生产迁移。PP-DEV 不写入；Main 不改规范、生产代码或测试。
