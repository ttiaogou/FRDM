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
- P0 其余优先旧链增量核对：B-23 的生产 `MomoSocialAdapter` 对结构读取、请求有效性及带 baseline ID 的发送确认重载均有显式 override；`ChatMessageReadCoordinator` 是这些重载的生产调用者。发送端实际消费三参 callback 的是 `AiReplyDraftCoordinator`→`ChatDraftSendPort`；任务书把旧两参发送端口写作 `ChatDraftInputPort` 与当前实际类型不符，生产旧两参入口在 `MomoSocialAdapter`/`MomoDraftTransactionController`，需以接口实际继承/接线逐项迁移，不能删 `ChatDraftInputPort.writeDraft/verifyDraft`。
- B-27：`MomoImageEntryPolicy.resolve`、`MomoAlbumSelectorInspector.resolve`、`MomoAlbumDirectoryInspector.resolveFreedom`、`MomoFreedomAlbumInspector.inspect` 当前可见调用在有效测试夹具，未发现生产调用；生产分别走 `resolveOwned`、`MomoAlbumSelectorInspector.inspect`、`resolveFreedomName`、`ownedSelectionTarget/ownedUnselectedTarget/ownedSendTarget`。这些是方法级退役候选，不等于删除其所在文件。`MomoAlbumDirectoryInspector.isConfirmed` 仍由 `MomoImageSendTransactionController` 生产消费，目录结构及新窗口证明必须 KEEP；`MomoFreedomAlbumInspector` 的其它 owned 方法也在实际相册执行路径调用。测试替换须保留错误窗口、重复项、树截断、选中数和目标新鲜性断言，不得整类清理。
- B-33/B-35：`FeedReturnVerificationPolicy.decide` 的当前生产调用位于 `AccountBrowseRuntime.observeFeedReturn` 并传入 `rootAvailable=true`；PAUSE_ROOT_UNAVAILABLE 仍有主动负例测试和 workflow 消费分支，暂不得删其缺 root 安全语义。`SocialBrowsePort.inspectFeedReturn` 与 `MomoSocialAdapter.override` 是全仓仅有的两个代码引用，`FeedReturnEvidence` 仅供该接口和 override 构造；当前没有生产 caller。列为 P4 的可退役旧链候选，须核对实际运行中替代的 `inspectFeed/captureVisibleFeedSnapshot/observeFeedReturn` 及接口外部合同后再删。
- B-37：`TaskPolicy` 被 `AiReplyDraftCoordinator` 生产消费；生产策略 registry 仍注册私聊/招呼策略。当前生产调用方式须按具体 `TaskPolicy` 成员核对，不能删除整个策略体系；`evaluateTrigger/perceptionConfig/recoveryDirective` 的显式调用目前仅见策略测试，作为方法级退役候选，保留真实使用的 `contextPolicy/modelContract` 及 registry。
- B-48—51：`MomoOcrVisualSymbolGuard.reconcile`、`MomoOcrTextSelector.selectPrimary` 当前调用存在于有效 OCR 回归测试；主 OCR 路径用 `reconcileWithTokens`。对 `reconcile` 可在等效迁移测试后移除旧包装；`MomoOcrTextSelector.kt` 是整个 selector 文件，未经单独整文件删除授权前保持 BLOCKED/不得伪报退役。`OcrPluginInstaller.downloadLatestPluginApk()`/`DEFAULT_PLUGIN_PACKAGE` 当前只有声明，主 UI 使用 `downloadPluginApk(packageName)`，但测试/兼容合同尚待精确确认。六个 `ic_floating_*.xml` 的代码/XML 搜索没有运行时引用；仓库唯一 `getIdentifier()` 是 `FreedomUi.kt` 查 Android 的 `alertTitle`，不是这些资源。仍须核对 manifest/资源别名、主题和实际构建打包；资源逐文件删除受单独整文件授权约束。B-36 的 AIDL/Manifest 是已登记宿主/插件合同，默认 KEEP；B-50 的配置/URI/codec 迁移属数据兼容，默认 KEEP，须保留升级回归。
- 本次 checkpoint 提交 `79ab2a133e4eec9080b5702526bfd00f99e99a3d` 的 Freedom CI `47658456735` 已 SUCCESS：架构、六个既有测试任务、两 APK 及适用签名检查成功，CodeQL/发布按条件跳过。远端 PP-DEV 已包含该 SHA；该 CI 不验证下述尚未实施的 HTA 代码。
- B9 尚未退出：249 个 FULL_TEXT 项的调用链、213 个 PARTIAL 项的正文/必要调用链、B-01—51 逐项实际生产/测试/外部合同引用映射仍待完成。不得据此开始宣称 P0 完成或提交 P1 的授权边界变更。当前尚无 HTA 生产源码修改、旧符号退役或业务测试结果。
- 下一步：基于固定清单与当前树增量完成 51 项符号引用索引、关键新旧入口/注册/测试引用及每文件实质处置；达到 B9 退出标准后才准入 P1。命令证据：`git diff --name-status 30616947bb73f702b29b846e86dbda107c700cdb..HEAD`、`git ls-files`、`gh run view 47657028610 --repo ttiaogou/FRDM --json status,conclusion,jobs`、上述两个本地 Python 命令。

## P0/B9 全仓候选符号反查增量（IN_PROGRESS，2026-12-06）

- 接续核验：本地 `PP-DEV`、`origin/PP-DEV` 与 GitHub 远端分支均为 `26cefa0ab848cf75d49cbd1865e2e57a03991559`；工作区在本次检查前干净。该检查点提交的 CI `47659379623` 已 SUCCESS：架构/资源检查、完整 Gradle 测试及结果门禁、Freedom/OCR 两 APK 构建及适用签名检查成功；CodeQL/发布按 workflow 条件跳过。此 CI 不证明未施工的 HTA 行为或真机结果。
- 早期候选提取使用 Unicode `\b`，会漏掉直接邻接中文的源码标识符，原 `/tmp/hta-p0-b-symbol-locations.tsv` 的60/57计数已废弃、不用于裁决。改用 ASCII 标识符边界重扫执行计划 §5，生成 `/tmp/hta-p0-b51-map-ascii.tsv`：51项均有对应记录，124个候选词在当前跟踪树逐条定位。候选含部分通用类型名称，不等同124项不同旧实现；该索引可导航定义、生产/测试及部分构建引用，含注释和类型词法命中，须逐项回读真实调用上下文。常用复核命令：`git grep -n -w '<symbol>' HEAD -- '*.kt' '*.java' '*.xml' '*.aidl' '*.kts'`，随后核对 import/alias、override、函数引用、构造/DI、Manifest/AIDL/XML、测试 fixture、字符串/序列化和 Gradle sourceSets。
- 索引已具体确认若干候选并与实际接线核对：`SocialBrowsePort.inspectFeedReturn` 只有接口 `business/src/main/kotlin/com/freedom/features/accountbrowse/ports/SocialBrowsePort.kt:257` 与 override `app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt:1508` 两个代码引用；目前仍须完整核对替代调用链和外部合同后才可退役。`TaskPolicy` 实际生产消费点在 `AiReplyDraftCoordinator`，两个策略和 registry 仍在生产接线；条目中拟退役成员不得外推成删除整个策略体系。`AndroidGestureDispatcher` 由 `AndroidAccessibilityGateway` 建立为实际平台实现，`GestureExecutionCoordinator` 是队列/租约事实消费方，不能只用 Runtime 测试代替平台段验证。B-08/B-15 的 adapter hook、实际 `RunSessionCoordinator` 服务连接路由及“不调用 adapter connected hook”的保护断言已在上文逐项记录。
- B-23 的接口和真实生产消费者复核仍按实际接口类型处理：消息阶段接口由 `ChatMessageReadCoordinator` 消费；三参数发送确认回调由 `AiReplyDraftCoordinator` → `ChatDraftSendPort` 消费，不能按执行计划中的旧名误删 `ChatDraftInputPort`。B-27 旧方法虽有测试使用，仍需在等效迁移并保留错误窗口/重复项/截断树/选择数/目标新鲜性保护后再处置。B-36/B-50 继续保留IPC/数据兼容边界；B-48 选择器整文件和 B-51 每个 drawable 都受单独整文件删除门禁，当前未删除。
- 本轮没有生产、测试、构建或规范修改；没有删除符号、没有改变任何门禁。P0 仍未达退出条件：463 个文件中 249 个 FULL_TEXT 项仍缺必要调用/职责闭环、213 个 PARTIAL 项仍缺全文或必要引用、51 项的每条旧符号与所有 caller/替代宿主/兼容合同/正负证据尚未全部组成可核销闭环。36个STG对象及ST-G01—11现已逐项映射到HTA批次，但均未因此核销。不得开始 P1。下一步按同一树索引的符号调用图及逐文件清单分组回读剩余生产/测试/注册调用链，逐项补齐具体处置和证据，再核验 P0 退出门槛。
- 全量词法符号索引已生成于临时路径 `/tmp/hta-p0-reverse-symbol-index.jsonl.gz`，覆盖当前跟踪的519个 Kotlin/Java/AIDL/XML/KTS/Gradle文件，索引30,207个标识符、23,079个生产/接口/配置声明及其代码引用位置，压缩体积3,977,064字节；同时保留 HTA 条目候选引用表 `/tmp/hta-p0-b-target-references.tsv`。该索引是固定当前树的一次性反查输入，不提交仓库。它提供逐词法声明/引用定位，不是Kotlin编译器解析结果；仍需逐符号回读解决同名重载、扩展函数/别名、动态字符串、反射、生成/构建与外部合同语义。不能按索引零命中裁定退役。
- 按索引核对了 B-51 的资源测试与构建治理引用：六个 `ic_floating_*.xml` 无生产资源调用，但 `tools/architecture/test_observability.py:831`、`test_lifecycle_recovery.py:1265–1276` 对菜单不再使用这些资源有显式断言，`pp_r00_freeze.json` 仍登记文件身份。它们因整文件删除需单独授权而暂 KEEP/BLOCKED，不得称为已删除；这些架构负例不赋予运行时职责。Workflow `android-build.yml` 的实际门禁为边界 unittest 与 `verify_boundaries.py`、business/core/gesture-core/gesture-runtime/app/ocr-plugin 六个测试任务及结果门禁、Freedom/OCR 两APK构建/适用签名检查；`gesture-android` 没有独立Gradle test source set，不能把 coordinator 测试等同真实平台段测试。
- 进度检查点提交 `61f687b0852cbdb734de59c8d48e204841cb86bc` 已推送到 `PP-DEV`，远端回读一致；Freedom CI `47659994350` SUCCESS（架构/资源、六个Gradle测试及结果门禁、两APK构建和适用签名均成功；CodeQL/发布按条件跳过）。该只含检查点文档的CI不证明源码审查退出、HTA行为或真机。

### STG 36 项稳定对象 → HTA 批次映射（仅映射，不核销）

下列编号及责任说明继承 `docs/tasks/active/FRDM-STG-subtransaction-governance.md` §6.1 的原36行表，稳定编号不变。此映射明确后续施工归属，不代替逐对象调用链复核/处置及验证。

| STG 对象 | HTA批次 | 施工落点 |
|---|---|---|
| 01 私聊详情 | P1/P2 | 入口与父租约 P1；普通阅读/绑定 P2 |
| 02 私聊头像 | P2/P3 | 私聊身份事务衔接 P2；共享资料采集 P3 |
| 03 私聊资料 | P3 | 共享资料页、身份及返回执行 |
| 04 历史搜索 | P2 | 局部搜索、历史边界与访问隔离 |
| 05 私聊 OCR | P2/P5 | 消费调用迁移 P2；旧接口治理 P5 |
| 06 私聊文字 | P2 | 草稿、绑定发送与确认回执 |
| 07 私聊图片 | P4 | 图片选择、发送与真实结果 |
| 08 图片重试 | P4 | 发送前核验、有限重试及终态 |
| 09 消息拦截 | P4 | 局部状态、弹窗与原会话返回 |
| 10 私聊返回 | P2 | 私聊会话返回及确认 |
| 11 招呼入口搜索 | P2 | 主列表入口定位与实际派发 |
| 12 招呼卡片 | P2 | 卡片入口重复准入迁移 |
| 13 招呼头像 | P3 | 资料身份采集共享执行 |
| 14 招呼资料 | P3 | 共享资料页、身份及返回执行 |
| 15 招呼详情 | P2 | 阅读、绑定、写入职责分层 |
| 16 招呼补采ID | P3 | 共享采集及迟到结果隔离 |
| 17 招呼 OCR | P2/P5 | 读取回调迁移 P2；旧接口治理 P5 |
| 18 招呼回复 | P2 | 验证身份、发送确认与持久化 |
| 19 返回招呼列表 | P2 | 真实列表确认与原账本 |
| 20 招呼退至私聊 | P2 | 原有优先级返回及交接 |
| 21 附近资料 | P1/P3 | 导航归属 P1；共享资料投影 P3 |
| 22 个人动态 | P3 | 复用唯一动态浏览宿主 |
| 23 附近返回 | P1/P3 | 授权及真实派发 P1；附近父页确认 P3 |
| 24 附近误入恢复 | P1/P3 | 归属/恢复证明 P1；附近业务消费 P3 |
| 25 公共动态详情 | P1/P4 | 正常访问准入 P1；阅读/返回闭环 P4 |
| 26 图片详情 | P1/P4 | 页面准入 P1；图片位置与回返 P4 |
| 27 视频详情 | P1/P4 | 页面准入 P1；媒体内容及回返 P4 |
| 28 评论 | P4 | 子页结果、关闭及父页确认 |
| 29 丰富度 | P4 | 内容评分与动作结果语义 |
| 30 动态位置恢复 | P1/P4 | 恢复与正常准入边界 P1；位置闭环 P4 |
| 31 动态返回 | P1/P4 | 动作授权 P1；原位置及推进确认 P4 |
| 32 弹窗 | P1/P4 | 安全动作边界 P1；结果事实 P4 |
| 33 导航 | P1/P3/P4 | 统一归属/派发 P1；业务目标确认由P3/P4消费 |
| 34 节点复核 | P1/P4 | 租约及最终实时安全 P1；结果消费 P4 |
| 35 恢复 | P1/P5 | 正常/恢复准入边界 P1；剩余旧链复核 P5 |
| 36 手势 | P1/P4/P6 | 执行安全 P1；子事务消费 P4；集中退化/设备验收 P6 |

状态仍为“已映射、未逐项核销”。P0 后续还需给每项补实际当前 callers、权威宿主、保留的安全事实、迁移或BLOCKED条件及测试依据；ST-G01—11 与36对象的批次映射已列在本检查点，但尚未通过逐项语义和测试核验。

### ST-G01—G11 → HTA 编号/批次映射（仅映射，不核销）

| STG问题 | HTA编号与批次映射 |
|---|---|
| ST-G01 资料页识别/ID自证门槛 | B-01/B-10/B-12；P1/P2/P3 |
| ST-G02 资料ID采集平行执行链 | B-10/B-12；P3 |
| ST-G03 招呼入口卡片重复准入 | B-13；P2 |
| ST-G04 聊天详情重复指纹 | B-05；P2 |
| ST-G05 私聊正常接管与局部readiness耦合 | B-01/B-04；P1/P2 |
| ST-G06 招呼阅读/身份绑定/回调耦合 | B-02/B-03/B-09；P2 |
| ST-G07 附近动态数量未知按原规则返回 | B-10；P3（KEEP原规则） |
| ST-G08 正常动态子页被异常恢复稳定样本阻断 | B-06/B-29；P1/P4 |
| ST-G09 读取、窗口与内容评分职责混合 | B-20/B-28/B-34；P4 |
| ST-G10 普通/图片/视频局部身份与Activity耦合 | B-06/B-29；P1/P4 |
| ST-G11 附近入口导航ticket/Activity匹配脱节 | B-07/B-14/B-26；P1/P3 |

编号映射从 STG 与 HTA 执行计划原条目建立，尚未替代当前调用链回读、逐项最终处置或验收。若回读发现责任归属与映射不符，更新实际证据和映射，不改稳定编号。

### B-38 / B-42 当前树调用链增量（均待施工/退役验收）

- B-38 `NodeSelector.matches` 实际搜索消费者为 `NodeTreeIndex.kt:249` 与 `NodeLocatorCandidateBuilder.kt:97,213`；诊断消费者 `NodeSelectorExplainer.kt:43` 经 `NodeSelector.criteria()` 收集逐条件 matched/cumulative/near-miss，而 `MomoSayHiAccessibilityInspector.kt:214` 以该结果输出只读诊断。`matches` 是短路布尔路径，`criteria` 是需完整逐条件计数的诊断路径，不是纯重复可直接删一份。测试 `NodeQueryProtectionTest.kt:399–417` 对常见捕获/未捕获文本保护两者等价；仍需覆盖所有字段、anyOf/noneOf、短路/查询预算及诊断统计，P5只能抽取共享逐字段谓词且保留各自遍历/输出合同，不合并diagnostic scan与生产查找。
- B-42 `MomoChatSampleArchiveDataStore.packageVerifiedArchive` 唯一正常封存生产接线到 `MomoChatSampleArchivePackager.packageVerifiedArchive`；同一DataStore的 `recoverPendingRuns` 到 `SessionSampleArchiveRecovery.recoverPendingRuns` 是异常恢复生产接线。两个 writer 都进行manifest目录校验、磁盘空间检查、递归写ZIP及封存完整性核验，但生命周期不同：正常路径直接发布目标ZIP并失败删除；恢复路径写临时ZIP、备份/原子替换、重验后才删原目录并清owner marker，还处理先前已发布archive与活动run。结论为 P5 复用底层目录写入/校验事实候选，保留各自事务外壳、owner marker、备份/恢复及原始目录清理次序，不删除两个有效入口。现有 `RunDiagnosticsStabilityTest.kt` 的 `SessionSampleArchiveIntegrityTest` 与 `SessionSampleArchiveRecoveryTest` 验证共享manifest/完整性、旧进程、近期unowned、已发布ZIP和恢复清理；正常`packageVerifiedArchive`直接成功闭环覆盖仍须确认。
- 最新映射提交 `634382912ebd758f88eace05fbadad2a9ebf1e1c` 已推送且远端回读一致；Freedom CI `47660571901` SUCCESS，架构/资源、六个测试任务/结果门禁、两APK及适用签名成功，CodeQL/发布按条件跳过。此CI验证当前提交，不改变P0审计未完成结论。
- 本文件为专项滚动接续入口，不替代 docs/audits 下治理四件套；实际施工时按现行治理规则更新权威台账，避免另立长期平行账本。
