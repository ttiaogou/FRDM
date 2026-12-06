# HTA 当前施工检查点

- 仓库：ttiaogou/FRDM；唯一授权分支：PP-DEV。
- 原审计固定 SHA：30616947bb73f702b29b846e86dbda107c700cdb；tree 7765fc51e1d5d2be859b1ac825a390ac4974929b。
- 本次资料入库前远端 HEAD：4fc25565279c3c00c385bcfc257983b956770541。仅新增专项施工文档，不改变生产代码、测试或正式规范。
- 00、02、04、ARCHITECTURE 已在远端更新；执行以实际 HEAD 的 AGENTS.md 和现行规范为准，evidence/spec-snapshots 仅供历史追溯，禁止恢复旧规则。ARCHITECTURE 中的目标边界仍待实施验证。
- 用户已说明原 Codex 工作区的16个未提交文件为已通过授权接口续作的 STG 遗留，不再合并；Codex 报告已备份并同步远端。重新开工仍检查工作区和实际 HEAD；不覆盖他人改动。
- HTA-A COMPLETE；HTA-B IN_PROGRESS：固定旧基线463个生产文件首次证据覆盖；249全文待调用链，213局部待补全文与调用链，1完整核销。B-01—B-51 待最终处置；不得把候选等同于已证冗余。
- **下一步 P0/B9**：阅读 [EXECUTION-PLAN.md](EXECUTION-PLAN.md)、[AUDIT-REGISTER.md](AUDIT-REGISTER.md)、[SOURCE-COVERAGE.txt](SOURCE-COVERAGE.txt)，依计划完成实际 HEAD 增量复核、全仓反向引用和最终裁决；达到退出条件后连续 P1—P6。
- 继承远端 STG 已实际完成事项，按最新源码、测试、任务书与治理记录核对，不重复施工；原审计报告记录的是历史事实，不是新 HEAD 已验证事实。
- 未进行本次 HTA 生产施工、构建或测试；原历史 CI 仅适用于对应 SHA，不能作为当前验收。

## P0/B9 增量核验（IN_PROGRESS，2026-12-06）

- 开工复核：`origin` 为 `https://github.com/ttiaogou/FRDM.git`；本地/远端 `PP-DEV` 均为 `d81fe086b2905d9fa3077a86ff40ff077b5f0d7f`，tree `1ad280d2b0afa9e2dc5ab3cb09cf41fb918d2aa6`，工作区干净。该 SHA 相对固定 B 审计基线 `30616947bb73f702b29b846e86dbda107c700cdb` 的差异为 34 个施工/规范文档文件；未发现生产源码、测试、构建或 CI 文件变化，故这些固定基线源码结论可作为候选证据继续复用，仍须对当前调用链逐项核对。
- 当前正式规范：本 HEAD 的 AGENTS.md、00—15 分片、ARCHITECTURE、持续治理规则、业务回归保护及治理四件套已读取。00/02/04 与 ARCHITECTURE 在当前分支已更新；以其现行内容为准，历史快照不作为权威。施工文档列明的四份规则修订不再是未入库前置阻塞。
- 当前树覆盖复核：对 `git ls-files` 的 app/business/core/gesture/ocr-plugin/ocr-plugin-api 生产 `src/main` 下 Kotlin/AIDL/XML 逐条比对 `SOURCE-COVERAGE.txt`，结果 463 条唯一路径全部匹配当前树（436 Kotlin、6 AIDL、21 XML，无遗漏或陈旧路径）。这是文件清单一致性复核，不等同语义调用链完成。原清单路径长度按每行分隔符计为 37,355 字符；历史 FNV-1a32 `b818240c` 对应原审计树，不重算覆盖表身份。
- 当前 SHA CI：Freedom CI `47657028610` SUCCESS；实际 job 中架构/动作安全、全部六个 Gradle 测试任务、业务/手势结果门禁、Freedom 与 OCR 插件 APK 构建及配置的签名检查均成功；CodeQL 与发布 job 按 workflow 条件 SKIPPED。该 CI 仅验证 `d81fe086`，不代表后续变更或真机通过。
- 本地基线：`python3 tools/architecture/verify_boundaries.py --root . --show-advisories` PASS；`python3 -m unittest discover -s tools/architecture -p 'test_*.py'` 307 tests PASS。检测器列出的 advisory 及候选不能视作缺陷或删除授权。Gradle 本地任务尚未执行。
- P0 候选符号索引的当前源码补查（仅作为本地一次性反查输入，不提交生成表）：B-01 `AndroidRecoveryExecutionGate.assess` 在 `AiReplyObservationRuntime.kt` 的 12 处生产调用分别位于 `ensureAndroidRecoveryReady`、`handleInspectionSnapshot`、`handlePrivateStartupDetailOwnership`（2处）、`handleObservedPrivateDetail`（2处）、`privateDetailSearchReady`、`observedConflictSourceCurrent`、`verifyConfirmedPrivateReturn`、`scheduleReturnToSessionList`、`privateReadDeferralPageReady`、`tryDeferUnreadableVisualVisit`；同一方法混有恢复/回归/搜索及普通访问，故只可逐调用迁移，不能删除整个 gate。现有 `BusinessRecoveryAdmissionProtectionTest.AndroidRecoveryExecutionGateTest` 保持 READY、包/模式、Activity、窗口代次负向保护；P1/P2 需增补普通详情缺 Activity 合法搜索和真正恢复仍 fail-closed 的对照证据。
- B-08/B-15：`ModeRuntimePort.onAccessibilityServiceConnected` 的唯一生产实现为 AI、AccountBrowse、Nearby 三个 adapter；源码全仓无 adapter 该方法的生产调用。AppCompositionRoot 的 `connectRuntime` 实际调用 `RunSessionCoordinator.onAccessibilityServiceConnected`，后者经原路由重新观察，没有调用 ModeRuntimePort 连接 hook；`RunSessionLifecycleProtectionTest.pageDrivenStartAndReconnectWaitForFreshRoute` 断言 connect 只观察、不会调用业务 runtime 的 connected 回调。断连仍沿 `RunSessionCoordinator.stopPageRuntime(... runtime.onAccessibilityServiceDisconnected)` 真实通知旧 runtime。AI/浏览的 `onRunStarted` 已分别经 `preparePageSelectedStartup(...resumeInterruptedRun)` 和 `restoreRecoveryAfterServiceReconnect` 承接当前路由启动；需保留这两条有效续接及停止/代次门禁。AI 旧 connected hook 中的无参 `scheduleInitialObservation()` 是唯一生产调用；该无参函数还有大量既有测试调用，必须逐测试迁移并保留原断言后才可退役。
- B-16/B-17：`GestureExecutionPort.kt` 保留 2/3/4/5 参数重载；5 参数默认实现降级到较短重载，生产 `AndroidGestureDispatcher` 为平台实现。`GestureExecutionCoordinator.dispatchPreparedExecution` 在原任务租约边界注入精确 command ID、target-current 及 context 检查；Android dispatcher 只在连续手势首段调用 `canDispatch`，回调续段直接 `dispatchSegment(index + 1, ...)`，当前未对续段增加空间移动再授权。`releaseContinuedPointer` 的零距离、1ms、`willContinue=false` 安全释放路径应保留。`gesture/gesture-android` 当前无 test source set，Freedom CI 的 Gradle 测试命令也未包含该模块测试；现有 Runtime 测试只保护 coordinator 接口，不能冒充 Android 续段真实派发/释放测试。P1 须迁移端口 fixture 并加入可执行等效保护，或准确登记设备验证缺口。
- 本次 checkpoint 提交 `79ab2a133e4eec9080b5702526bfd00f99e99a3d` 的 Freedom CI `47658456735` 已 SUCCESS：架构、六个既有测试任务、两 APK 及适用签名检查成功，CodeQL/发布按条件跳过。远端 PP-DEV 已包含该 SHA；该 CI 不验证下述尚未实施的 HTA 代码。
- B9 尚未退出：249 个 FULL_TEXT 项的调用链、213 个 PARTIAL 项的正文/必要调用链、B-01—51 逐项实际生产/测试/外部合同引用映射仍待完成。不得据此开始宣称 P0 完成或提交 P1 的授权边界变更。当前尚无 HTA 生产源码修改、旧符号退役或业务测试结果。
- 下一步：基于固定清单与当前树增量完成 51 项符号引用索引、关键新旧入口/注册/测试引用及每文件实质处置；达到 B9 退出标准后才准入 P1。命令证据：`git diff --name-status 30616947bb73f702b29b846e86dbda107c700cdb..HEAD`、`git ls-files`、`gh run view 47657028610 --repo ttiaogou/FRDM --json status,conclusion,jobs`、上述两个本地 Python 命令。
- 本文件为专项滚动接续入口，不替代 docs/audits 下治理四件套；实际施工时按现行治理规则更新权威台账，避免另立长期平行账本。
