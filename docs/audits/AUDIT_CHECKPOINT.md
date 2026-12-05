# AUDIT_CHECKPOINT — PP 当前治理检查点

## PSC-A 补充施工检查点（A1 授权裁决 / A2 诊断启动 / A3 样本 I/O）

- 仓库：`ttiaogou/FRDM`；唯一授权分支：`PP-DEV`；阶段起点/最近核验 HEAD：`01861bad7977af398023e47c56424ecc96717d09`；执行时本地与 origin 一致且工作区干净。当前状态：IN_PROGRESS；未提交 diff 仅属于 PSC-A，本地尚无 Gradle wrapper 或安装 Gradle/kotlinc。
- A1 已实施但待整体验收：`MonitorStore.setRunning` 传播实际 `commit()` 结果，start 先耐久写入再启动诊断并由 volatile gate 关闭并发派发窗口；失败 start 不放行业务。stop 先关闭本进程派发、尝试同步耐久提交，失败时仍执行诊断/运行时清理并向调用者报告；失败 stop 的旧磁盘 `true` 可能在进程异常退出后恢复，风险明确保留。MainActivity start 使用现有用户命令路径内的后台线程；stop 同步 I/O保留，完全异步化因尚无可证明的异步撤权/持久化顺序而 DEFERRED，成本未作设备测量。
- A2 已实施待验证：RunDiagnosticsManager 现有 serial writer 完成目录准备、历史 run 恢复和 OCR 中断恢复；通过现有 diagnostics port 初始化回调通知 Service，授权门闩只有恢复成功后开启。`recoverPreviousRunIfNeeded` 磁盘扫描不持有 manager 全局监视器；begin/finish 用生命周期串行锁保持顺序，marker I/O 在 manager 全局锁外，避免观察事件等待该磁盘 I/O。MonitorStoreRepository 不再同步扫描/恢复。marker 写入语义细节仍归 PSC-C。
- A3 已实施待验证：MomoChatSessionSampleStore 的 bounded single-thread writer 承载 detached 节点树序列化/文件写入、启动及封存；节点录入绑定 run directory/generation；封存前关闭准入并在同一队列排于已接收节点写入之后。拒绝/写失败/旧代次计数进入归档 manifest，页面日志明确“入队不代表文件已提交”。实际 Runtime 使用异步 begin/finish；旧同步端口保持兼容。AI 启动仍以 archive directory 创建成功为业务启动条件。
- 当前实际 diff 文件：MainActivity、FreedomAccessibilityService、MonitorOverlay、MomoChatSampleNodeTreeStore、MomoChatSessionSampleStore、MomoSocialAdapter、RunDiagnosticsPort、RunSessionCommandUseCase、RunSessionCoordinator、MonitorStore、MonitorStoreRepository、RunDiagnosticsManager、MonitorKeepAliveService、AppEntryAuthorityProtectionTest、RunSessionLifecycleProtectionTest、RunDiagnosticsStabilityTest、AiReplyObservationRuntime、ChatSessionManagementPort、RunStatePorts、tools/architecture/test_lifecycle_recovery.py、test_entry_authorization.py、test_observability.py、RESPONSIBILITY_MAP.md、AUDIT_REGISTER.md、AUDIT_CHECKPOINT.md；新增/删除文件：0。
- 已执行最终 Python 验证：`python3 -m unittest discover -s tools/architecture -p 'test_*.py'` 共 298 项 PASS；`python3 tools/architecture/verify_boundaries.py --root .` PASS；`git diff --check` PASS。checkout 无 Gradle wrapper 且未安装 Gradle/kotlinc，Kotlin/Android 单测和双 APK 未本地执行；真实 PP-DEV CI 尚待提交后运行，必须等待所有必需 jobs 成功后才能进入 PSC-B。设备和线程耗时测量 NOT_RUN。
- 下一执行位置：审阅 25 个既有文件的完整 diff，并在写入前再次确认本地/远端 PP-DEV HEAD 均为 `01861bad7977af398023e47c56424ecc96717d09`；提交并推送单一 PSC-A 原子变更，查询该 commit 的完整 CI/APK 结果。CI PASS 后转 PSC-B1；若失败，只在 PSC-A 修复并再次验证。

## PDC-E 补充纠正：权威状态所有权封闭

- 阶段基线：`78631e9d41fa6d490a462d12bbfb6d9b8f26249c`；核验仓库 `ttiaogou/FRDM`、分支 `PP-DEV`、origin 与远端 HEAD 一致、工作区干净。仅处理 E-R01/E-R02，不重开 PDC-E 其他工作。
- E-R01：`AiReplyTaskOwnership` 将两个 `AiReplyTaskSliceQuota` 实例收为私有状态。生产调用者原本只通过 owner 记账/切片/重置事务，状态读取改用既有完成数/达到阈值只读投影；现有业务测试不再直接取得或修改 quota 对象。
- E-R02：`PrivateMessagesTraversalTaskExecutor` 的四个检查点字段保留公开只读属性、setter 改为 private；executor 内既有 `prepareConfirmedSendReturnCheckpoint` 和 `restore` 继续唯一写入。Runtime 保留读取权，测试夹具通过实际确认发送事务或现有 checkpoint restore 建立状态，不新增生产 setter。
- 保护：在现有 A02 职责归属测试中扩展配额对象可见性、四字段 private setter 及跨文件写入扫描，并注入外部 quota reset/检查点赋值退化确认检测失败。业务测试继续覆盖收据去重、配额阈值、交接、检查点生成/恢复及历史遍历。
- 涉及范围：两个既有生产 owner、三份既有业务测试、两个既有架构测试、OWN-09/OWN-12 职责记录与本检查点。无新增/删除文件，无持久化格式或流程变化。
- 验证状态：在完成所有相关业务回归、架构检测、退化注入、完整 PP-DEV CI 前不得验收本补充施工。真机行为无变化；不扩展 PDC-H 设备任务。
- 提交：NONE；下一步完成相关 Gradle 黄金闭环和全量架构测试，复核 diff 后一次提交并等待 CI。

## PDC-H 全专项汇总验收

- 仓库：`ttiaogou/FRDM`；授权分支：`PP-DEV`。H 阶段基线 `513c06812fa2fe1ca8be16211cd09b1a0669725e`（PDC-G）；核验时本地/远端均为该 SHA、工作区干净。只核验 PDC-A 至 G 的既有施工，不重开专项审计。
- PDC-A：以 `65cb52314e16be3909f38209085600475b174c7f` 为冻结基线，无阶段代码提交；该 HEAD 的基线工作流 [47411197932](https://github.com/ttiaogou/FRDM/actions/runs/47411197932) 成功。
- 阶段提交与 CI：B `19f69b0ae16f31d41cd1e8a463f9cc443fe0269e` / [47422411435](https://github.com/ttiaogou/FRDM/actions/runs/47422411435)；C `d1685270c8e9e3dbdb623fc3a0a708a2bbf3d7c4` / [47424025090](https://github.com/ttiaogou/FRDM/actions/runs/47424025090)；D `5bfcc616dd5087c76eb62d661b47ab6b07c93140` / [47426993520](https://github.com/ttiaogou/FRDM/actions/runs/47426993520)；E `e6bbe0750a6e7e1062d73c4d2406b11e5d71b0cf` / [47430725177](https://github.com/ttiaogou/FRDM/actions/runs/47430725177)；F `35207585e3ab4c9f638be97ebb0e74ed1fad970f` / [47474459179](https://github.com/ttiaogou/FRDM/actions/runs/47474459179)；G `513c06812fa2fe1ca8be16211cd09b1a0669725e` / [47475884477](https://github.com/ttiaogou/FRDM/actions/runs/47475884477)。七个对应工作流均 SUCCESS；各自架构、全模块测试、Freedom debug APK、OCR plugin debug APK jobs 均 SUCCESS。CodeQL 与发布 jobs 按分支工作流条件 SKIPPED，不计作通过。
- H1 净差异（A–G，对比基线至 G）：23 个既有文件修改，其中生产 12、测试 8、治理文档 3；新增/删除文件均为 0；源码及测试合计 `+747/-262` 行。改动分布在 `app`、`business` 和 `tools/architecture`；未触碰 Gradle 构建配置，九模块与依赖方向不变。完整文件及父链可由上述阶段提交追溯。
- H2 整体审计：所有提交在 `PP-DEV` 直线历史，从 B 到 G 每个原子提交父 SHA 均为前阶段提交；无跨分支搬运、重写历史、架构平行层、第二状态中心或新导出/恢复入口。原有统一入口、租约/写权、代次、手势、安全和三条业务闭环保护保持在原边界。阶段职责变化限于既有 owner：HTTP 公共机制、读取重试生命周期、私聊/招呼状态归属、Momo 瞬态状态归位及无消费者端口项清理。
- H3 验证：PDC-A 基线与 B–G 每阶段 CI 均回读为 SUCCESS；全部适用全模块行为/组件与架构 job 通过；两份 debug APK 每阶段均构建通过。当前 G CI 即最终生产代码验证 SHA。CodeQL/正式发布按工作流条件跳过。`git diff --check` 与最终分支/远端一致性通过。
- H4 退化证据：复用现有隔离负向保护，不改变测试期望。B 的 A09 范围迁移已有“回读移位会被顺序断言拦截、恢复后正例通过”的记录；D 的 `CrossOwnerStateTest.test_model_failure_retry_lifecycle_stays_inside_read_coordinator` 与 F 的 `PlatformComponentOwnershipTest.test_greeting_page_transaction_markers_stay_with_adapter` 在内存夹具中先核对当前正例，再注入越权状态并断言拒绝，均包含在通过的架构测试/CI 中。C 的 transport 测试覆盖超时、编码/解析、非 2xx、响应超限及连接释放；E 的业务测试覆盖错任务、缺租约及未确认/重复确认阻断；G 验证移除项没有任何生产/测试/资源/反射消费者且重新编译通过。没有向目标分支注入退化代码，也未新增测试文件。
- H5 设备与长时：真机三闭环、OCR/返回/导出实际设备行为及 5m/1h/5h/24h 压力均 NOT_RUN；云端没有真机。架构和 CI 通过不能替代设备验收；需要设备证明的正式发布验收仍待完成。
- H6 治理：R09G-G01/G02/G03 保持 RETAINED；G04 的两个死端口声明已精确清理，剩余接口、fallback 和兼容重载 RETAINED；G05 标为 DEFERRED（缺少逐项职责证据，不以文件长度拆分）；OCR 旧 Binder/AIDL 及 GesturePolicyPort 相关资产按原限制保留。未将设备、外部版本兼容、观测容量或其他开放事项核销；核销索引不变。PDC-H 不修改生产代码或测试。

- H 提交及其文档 CI 结果在本检查点提交后的交付报告中列示；本检查点以 PDC-G SHA `513c06812fa2fe1ca8be16211cd09b1a0669725e` 作为专项代码验收基线。
