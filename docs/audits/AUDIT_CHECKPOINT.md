# AUDIT_CHECKPOINT — PP 当前治理检查点

## PSC-A 完成记录（A1 授权裁决 / A2 诊断启动 / A3 样本 I/O）

- 仓库：`ttiaogou/FRDM`；分支：`PP-DEV`；PSC-A 完成提交/当前 PSC-B 起点：`45e9ffff136f87682e6aab1c48026e7bb302b012`，远端 CI `47486887263` SUCCESS。A 阶段生产及治理文件仅以该提交事实为准；旧检查点中的 `01861bad...`、未提交 diff 及“尚无 Gradle”描述已过期。
- A1：实际检查 SharedPreferences `commit()` 结果；启动耐久提交失败不放行，停止失败不派发并继续撤权/清理；停止提交仍同步，完全异步化 DEFERRED。异常退出后旧磁盘授权可能在进程恢复时重新采用的风险仍未解决。
- A2/A3：复用现有 RunDiagnosticsManager 和 Momo 样本 store writer；维持 run/代次隔离与原授权门禁。对应的生产差异及规范证据见 PSC-A 提交和当时 CI。
- 当前阶段状态：PSC-A COMPLETE；PSC-B 为进行中。设备线程成本、长时压力、stop 失败后进程重启恢复风险仍未验/未解决，不能标作已修复。

## PSC-B 回复账本工作包检查点

- 仓库：`ttiaogou/FRDM`；授权分支：`PP-DEV`；阶段起点 HEAD：`45e9ffff136f87682e6aab1c48026e7bb302b012`。PSC-B 首次提交的 parent 为该 SHA；截至本检查点，本地与远端已有 `1d9a31a24362fed8dfb4c14d4c69548a63f14d1d`，当前工作区仅有待提交的测试与治理纠正差异。
- 已实施：既有两个 Repository 增加批量段队列及 compare/write/readback 路径；相同写入跳过；Coordinator 的请求账本认领、分段队列建立、发送前 SENDING 证据和重置清理移到既有后台 executor，回调复核代次、租约和新鲜 composer。发送证据读回失败不会派发手势；旧段队列冲突拒绝且不部分写入。
- 同步边界保留：`confirmSendTransaction` 必须在返回最终确认 ID 前持久化段 SENT 与整任务 SENT，Runtime 随后才计数/返回；将其改成异步需要改动既有同步观察结果契约及其页面/租约续接链。本轮不在存储确认未获验证时推进计数，余下恢复读、收据和终态确认的同步仓储事务已识别，需在现有契约内继续证明可移出调用线程；不宣称全路径无同步 I/O。精确 SENT 和异步准入的测试证明见代码测试。账本绝对容量/安全淘汰期限没有合同，按 PSC-B DEFERRED 保留。
- 已验证：`gradle :business:test` 全部 1048 项 PASS；`ReplyLedgerPersistenceTest` 28 项 PASS；三项 PSC-B 适用架构测试 123 项 PASS；全量架构测试 298 项 PASS；`verify_boundaries.py` PASS；Freedom `:app:assembleDebug` PASS。首轮 CI `47491686638` 的架构门禁、Freedom APK、OCR APK 均 PASS，模块测试 job FAIL；Actions 日志/附件下载被代理以 HTTP 403 阻断，故无法直接确认其全部失败项。本地复跑同一模块测试命令时复现 `AiModelFailureDiagnosticsTest.coordinatorLogsCorrelatedTechnicalFailureAndNeverAttemptsInput`：旧夹具未为新增空输入框复核提供 VERIFIED 结果；现已修正夹具并单测 PASS。随后本地所有可运行模块测试（不含需要外部 OCR 模型下载的 `:ocr-plugin:testDebugUnitTest`）PASS；`verify_gesture_behavior_results.py` PASS，`verify_business_results.py` 因 OCR 插件保护测试未运行而 BLOCKED。当地 `:ocr-plugin:prepareBundledOcrModels` 同样被代理 HTTP 403 阻断，不能把该保护门禁记作通过。Correction CI 尚待提交后运行。
- PSC-B 首次提交实际文件：`AiReplyDraftCoordinator.kt`、`ReplyTaskRepository.kt`、`ReplySegmentTask.kt`、`LocalReplyTaskRepository.kt`、`LocalReplySegmentTaskRepository.kt`、`AiReplyDecisionAndDraftProtectionTest.kt`、`ReplyLedgerPersistenceTest.kt`、`AUDIT_REGISTER.md`、本检查点；第二次仅纠正测试 fixture 和同步治理事实。当前 correction diff：`RunDiagnosticsStabilityTest.kt`、`AUDIT_REGISTER.md`、本检查点；新增/删除 0。首次提交 `1d9a31a24362fed8dfb4c14d4c69548a63f14d1d` 已推送，correction 尚未提交。
- 下一步：复核此最小测试夹具修正、全量测试结果和治理 diff；在 PP-DEV 原子提交并推送 correction，等待新的完整 CI。CI SUCCESS 前不得进入 PSC-C。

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
