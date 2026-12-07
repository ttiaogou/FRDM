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
