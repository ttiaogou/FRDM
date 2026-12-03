# 测试清理候选与替代保护证明 — 2026-11-30

## 审计基线与结论

- 仓库：`ttiaogou/FRDM`
- 分支：`PP`
- 审计 HEAD：`8cd829492f7dd98e672ac505b2a4846410c95a1d`
- 本文是候选处置审计，不执行清理；本轮不删除、合并、改名或冻结任何测试。
- 当前三条黄金入口是私聊、收到招呼、浏览。主入口断言业务结果；具体阶段的支撑测试仍可保留，除非其独有失败边界已被另一处行为等价证据完整接替。
- 测试归属台账中的 `MERGE_TO_GOLDEN` 仅表示归属方向，不代表已证明重复或可删除。
- 证据限制：黄金入口主要在 JVM 中组合生产策略/账本与合成观察；不等于 Android 真机回放。最近 GitHub Actions 在本基线 `8cd8294` 通过，但不能替代本文逐项的断言等价检查。

## 处置判定规则

| 判定 | 含义 |
| --- | --- |
| `保留：边界独有` | 主入口未覆盖该失败边界，支撑测试继续提供独立保护。 |
| `保留：仅部分替代` | 主入口已覆盖部分业务后果，但支撑测试还有未被等价覆盖的阶段/异常。 |
| `保留：无生产关联待核` | 测试触达策略，但当前没有找到生产调用链；先核实代码/意图，不以猜测为由删除。 |
| `保留：历史非发现` | 文件中的 `historical_*` 方法不被 unittest 常规发现；它当前不是有效 CI 回归保护。保留其审计材料，另行决定如何把有价值行为转成活跃测试。 |
| `保留：运行诊断` | 为诊断证据生命周期提供保护，黄金业务结果入口没有替代它。 |

## 候选逐项替代关系

| 候选 | 原测试/范围 | 接替入口或测试 | 替代证明与仍有的失败边界 | 处置 |
| --- | --- | --- | --- | --- |
| D-01 私聊返回游标 | `R02PrivateReturnTraceTest.restoredBottomToTopCursorRetainsProcessedRowAndNextCandidate` | `PrivateMessagesGoldenClosureTest`；`PrivateMessagesCheckpointRecoveryTest` | 黄金入口证明返回后可继续业务；检查点恢复测试覆盖未完成详情恢复。现有证据未证明黄金入口覆盖底部到顶部游标恢复、保留已处理行、选择下一候选且不重放旧收据。 | 保留：边界独有 |
| D-02 读取超时/迟到/重复回调 | `R02MessageReadTraceTest.timedOutReadLateCallbackAndDuplicateResultDoNotReachNewBusinessRead` 及 OCR/消息投影测试 | 私聊黄金入口的合成已读上下文；现有读取/OCR支撑测试 | 黄金入口能证明上下文进入业务流程，但没有复现异步超时、迟到回调、重复回调跨代次隔离，也没有完整替代 OCR 行归属、方向/顺序和媒体语义投影。 | 保留：仅部分替代 |
| D-03 草稿输入、媒体账本与运行时 follow-up | `R02DraftInputTraceTest.orderedWritesReadsAndFixedDwellRemainUnchanged`；`R02MediaLedgerTraceTest.sameThresholdRequiresImageThenInterceptionAndDurableConfirmation`；`AiReplyObservationRuntimeTest.m04dObservedPrivateFollowUpsFinishInOrderBeforeTraversalCompletion` | 私聊黄金入口 | 黄金入口覆盖确认收据、媒体待办/确认和计数结果。R02 仍单独验证写入—读回—停留—发送顺序及“图片后拦截再持久确认”；m04d 运行时链还覆盖 follow-up 完成先于遍历完成，邻近用例覆盖未知图片、拦截重试、错误返回、检查点失败和仅拦截收敛。没有证据证明这些阶段边界可由黄金入口完全替代。 | 保留：仅部分替代 |
| D-04 招呼发送/返回与交替 | `greetingConfirmedSendArchivesFinalChatAndUsesOnlyGreetingSafeReturn`；`greetingCannotRequestBackUntilConfirmedSendIsDurablyRecorded`；`l10cTwoCompleteSlicesCanAlternateAgainWithoutReplayingOldReceipts` 及招呼支撑用例 | 收到招呼黄金入口 | 黄金入口覆盖唯一发送记录、正确联系人返回、计数及私聊恢复；运行时用例覆盖实际协调流程、持久化前禁止返回、两轮交替与旧收据不重放。黄金入口不是对上述运行时链的完整替代。 | 保留：仅部分替代 |
| D-05 招呼昵称点击命中策略 | `MomoSayHiNicknameClickHitPolicyTest` | 未找到接替入口 | 测试覆盖认证图标/同级可点击控件拒绝、昵称或行祖先接受、点击源位置校验。源码检索只找到策略定义和该测试，未发现 `app/src/main` / `business/src/main` 的生产调用。招呼黄金入口不验证 Android 节点命中。生产关联尚待确认，因此无替代证明。 | 保留：无生产关联待核 |
| D-06 招呼导航/行点击不同策略 | `MomoSayHiCardListTapPolicyTest`、`MomoSayHiRowClickHitPolicyTest`、相关 readiness/导航策略测试 | 招呼黄金入口及 adapter/runtime 调用链 | 卡片导航、列表行、头像/昵称是不同目标与准入边界；生产调用存在。黄金入口只覆盖闭环层导航结果，不能证明各节点来源拒绝、目标选择和就绪准入等价。 | 保留：边界独有；不可按“都是点击”合并 |
| D-07 11 个 R02 trace suite 元数据项 | 见下方逐项清单 | 私聊/招呼/浏览黄金入口及共享支撑测试 | 元数据项本身只是登记名；实际保护由对应 Kotlin 测试文件提供。三个黄金入口没有接替这些所有独立边界。逐项见下表。 | 全部保留 |
| D-08 旧媒体入口删除边界 | 活跃检查 `tools/architecture/test_m04_media_click_freeze.py::test_retired_manual_media_entry_is_absent` | 私聊媒体黄金路径、媒体运行时测试 | 该检查证明已退役的手动媒体入口及协议标记未重新进入产品源码。黄金业务路径证明正常媒体闭环，不能证明旧手动入口不复活。历史哈希方法不属于这条活跃断言。 | 保留：边界独有 |
| D-09 36 个 Python 架构文件中的历史方法 | 详见附录 A | 当前被发现的 Python 架构检查、三个黄金入口（仅部分行为相交） | 36 个文件没有 unittest 可发现的 `test_*` 方法；主要是 `historical_*` 方法/辅助逻辑，常规 `unittest discover -p 'test_*.py'` 不执行它们。它们当前不构成 CI 活跃保护，也没有逐条证明历史断言已被替代。 | 保留：历史非发现；先盘点历史意图与活跃覆盖，不整批删除 |
| D-10 诊断证据生命周期 | 15 个诊断测试套件（见下方清单）及诊断台账条目 | 无黄金入口接替 | 这些测试覆盖事件 schema/兼容入口、日志预算、分类、incident 生命周期、证据筛选/导出、存储、样本归档完整性和恢复。它们保护运行诊断与恢复证据，不是业务成功证明；黄金入口没有替代。 | 保留：运行诊断；后续按诊断使用者/故障处置价值分别审查 |

### D-07：R02 trace 实际断言边界

| Trace suite / 测试 | 业务关系 | 黄金入口接替情况 | 当前处置 |
| --- | --- | --- | --- |
| `R02GreetingsTraceTest.visitFilterNeverErasesRecoveryOrConfirmedWorkAcrossReentry` | 招呼重入时保留恢复项和已确认工作 | 黄金招呼入口覆盖收据/交接结果；未证明重入筛选保留语义 | 保留 |
| `R02ImagePagingTraceTest.twoVerifiedSwipesAndUncertainEvidenceProduceFixedDecisionTrace` | 两次翻页确认、不确定/缺失/异常位置证据 | 浏览入口确认图片进度并验证返回；未证明不确定证据的完整决策序列/终态保护等价 | 保留 |
| `R02MessageReadTraceTest.timedOutReadLateCallbackAndDuplicateResultDoNotReachNewBusinessRead` | 迟到与重复异步读取隔离 | 无等价替代 | 保留 |
| `R02PrivateReturnTraceTest.restoredBottomToTopCursorRetainsProcessedRowAndNextCandidate` | 私聊游标恢复与候选续行 | 仅覆盖一般返回续行，恢复游标/防重放未替代 | 保留 |
| `R02DraftInputTraceTest.orderedWritesReadsAndFixedDwellRemainUnchanged` | 草稿写入、读回、停留和发送次序 | 黄金入口未证明平台输入次序 | 保留 |
| `R02MediaLedgerTraceTest.sameThresholdRequiresImageThenInterceptionAndDurableConfirmation` | 同一业务阈值下图片、拦截与持久确认的次序 | 黄金入口覆盖业务收据，不覆盖所有中间事务次序 | 保留 |
| `R02IdentityTraceTest.provisionalAndDuplicateNamesStayTransientUntilPlatformEvidence` | 暂定/重名身份需等待平台证据 | 主入口未证明身份置信等级和持久化边界等价 | 保留 |
| `R02RecoveryTraceTest.boundedBackoffContinuesUntilMatchingUserStop` | 有界退避持续到匹配的用户停止 | 黄金入口未覆盖重试时序和停止身份匹配 | 保留 |
| `R02OwnershipTraceTest.handoffAndNewGenerationPreserveExclusiveWriteAuthority` | 任务交接与新代次的独占写权限 | 招呼入口覆盖基本交接；未证明旧代次不能继续写 | 保留 |
| `R02PageRoutingTraceTest.foreignAndUnknownPagesNeverAcquireRegisteredRoute` | 外部/未知页面不能取得已注册路由 | 黄金入口按合成合法页面执行；路由准入失败边界仍独立 | 保留 |
| `R02GestureDispatchTraceTest.serialTapRequestsPreserveExactPayloadAndCompletionOrder` | 串行 tap 的载荷和完成顺序 | 主入口不执行平台手势派发；独立共享动作准入边界 | 保留 |

### D-10：诊断测试的服务边界

当前证据清单登记的诊断测试：

`RunDiagnosticEventSchemaTest`、`RunDiagnosticTypedIngressCompatibilityTest`、`RunLogBudgetPolicyTest`、`RunIncidentClassificationPolicyTest`、`D02RClassificationPriorityTest`、`D02RIncidentLifecycleTest`、`D02RIncidentExportTest`、`D02RRecoveryNodeEvidenceTest`、`RunIncidentAiExportSelectionTest`、`RunIncidentEvidenceStoreTest`、`R10bAnomalyNodeEvidenceTest`、`D01cCombinedExportTest`、`SessionSampleArchiveManagerTest`、`SessionSampleArchiveIntegrityTest`、`SessionSampleArchiveRecoveryTest`。

替代保护结论：三条业务入口不替代上述诊断断言。若未来要压缩，应先逐项确认该诊断结果是否被真实故障恢复、用户/开发者导出或取证流程使用，再证明合并后的测试仍能发现相同的证据丢失/错分/无法恢复故障；否则保留。

## 当前不能声称的事

1. 不能声称 371 个测试文件已经逐个证明重复或已由三个黄金入口替代。台账分类是归属索引，不是断言等价证明。
2. 不能把 `MERGE_TO_GOLDEN`、`SUPPORT` 或文件数量目标作为删除依据。
3. 不能把 36 个未被 unittest 发现的历史文件算作当前 CI 正在保护的行为；也不能在尚未解释历史意图前把它们批量删除。
4. 不能声称黄金入口已覆盖 Android OCR、真实节点树、设备手势、平台导航和所有真机异常路径。
5. 本阶段无授权清理动作；所有上述项目均保留。后续每个删除/合并候选必须附“旧断言 → 新断言 → 同一失败注入导致新测试失败”的可复核映射。

## 附录 A：未被 unittest 常规发现的 Python 历史文件（36）

```text
tools/architecture/test_pp_d01c_combined_export_migration.py
tools/architecture/test_pp_m01e_private_detail_message_search.py
tools/architecture/test_pp_r00_freeze.py
tools/architecture/test_pp_r01_contract_freeze.py
tools/architecture/test_pp_r02_trace_evidence.py
tools/architecture/test_pp_r04_greeting_message_migration.py
tools/architecture/test_pp_r04_helper_convergence.py
tools/architecture/test_pp_r04_node_read_migration.py
tools/architecture/test_pp_r05_avatar_transaction_migration.py
tools/architecture/test_pp_r05_draft_transaction_migration.py
tools/architecture/test_pp_r05_facade_convergence.py
tools/architecture/test_pp_r05_follow_up_boundary_migration.py
tools/architecture/test_pp_r05_greetings_state_migration.py
tools/architecture/test_pp_r05_image_transaction_migration.py
tools/architecture/test_pp_r05_inbox_identity_migration.py
tools/architecture/test_pp_r05_interception_transaction_migration.py
tools/architecture/test_pp_r06_diagnostics_migration.py
tools/architecture/test_pp_r06_greeting_evidence_migration.py
tools/architecture/test_pp_r06_message_read_evidence_migration.py
tools/architecture/test_pp_r06_page_evidence_migration.py
tools/architecture/test_pp_r06_private_candidate_migration.py
tools/architecture/test_pp_r07_greeting_visit_migration.py
tools/architecture/test_pp_r07_message_read_lifecycle_migration.py
tools/architecture/test_pp_r07_page_observation_migration.py
tools/architecture/test_pp_r07_paired_task_lifecycle_migration.py
tools/architecture/test_pp_r07_private_visit_migration.py
tools/architecture/test_pp_r07_recovery_lifecycle_migration.py
tools/architecture/test_pp_r07_send_follow_up_lifecycle_migration.py
tools/architecture/test_pp_r08_activity_export_presentation_migration.py
tools/architecture/test_pp_r08_browse_runtime_migration.py
tools/architecture/test_pp_r08_chat_page_contract_migration.py
tools/architecture/test_pp_r08_composition_history_migration.py
tools/architecture/test_pp_r08_diagnostic_serialization_migration.py
tools/architecture/test_pp_r08_draft_diagnostics_migration.py
tools/architecture/test_pp_r08_momo_read_fallback_convergence.py
tools/architecture/test_pp_r08_private_viewport_policy_migration.py
```


## 当前 PP 状态核对（阶段六，基线 `c2332beb`）

本节更新上文所依据的旧快照；上文 D-01 至 D-10 的原始判断保留为重建前审计记录，不能再当作当前 PP 文件状态。

### 已发生的测试重建与当前测试规模

- 重建基线提交：`19ab9864023fe459537868f44668da3e59ae2f8e`。
- 原测试恢复分支：`pp-tests-legacy-20261130`，当前可查询到。
- 重建提交：`339114e882a0a933f269d118496fe6fefc3b947c`，GitHub 记录 298 个文件删除、1 个基线文档新增、1 个能力映射文件修改。此前已完成的私聊游标、浏览翻页和媒体账本整合另有提交记录。
- 当前 `PP`（`c2332beb`）有 38 个含可发现 `test_*` 方法的 Python 架构测试文件（共 166 个方法）、3 个 Kotlin 黄金闭环测试文件；可执行测试文件合计 41 个。
- 另有 16 个以 `test_*.py` 命名但不含可发现 `test_*` 方法的 Python 模块（共 81 个 `historical_*` 方法）。逐项检查导入关系后，16 个模块全部可从当前活跃架构检查到达，属于共享辅助依赖；不得将其误报为 16 个独立测试入口，也不能在未迁移其被使用的辅助定义前删除。
- 测试重建提交后新增 13 个 Python 文件：12 个零发现用例的共享/历史辅助模块，以及 1 个含活跃检查的 incident 截图覆盖文件。它们使按文件名统计的集合从 45 增至 58，但可发现业务/架构测试入口为 41。当前文件数仍须按“可执行测试入口”与“共享辅助模块”分别报告，不能把辅助模块数当成活跃测试套件数。

### 已经有替代证据并已完成的合并

| 旧保护 | 当前接替 | 状态 |
| --- | --- | --- |
| 私聊返回游标：恢复视口兼容/连续性、保留已处理项和收据、防重放、继续下一用户（D-01） | `PrivateMessagesGoldenClosureTest`；合并记录与退化边界见 [TEST-CONVERGENCE-BATCH2-20261130.md](../archive/testing/TEST-CONVERGENCE-BATCH2-20261130.md)，提交 `74a57ba3813a95dc86249a4d33b1817e615223bd` | 已合并；原独立入口不在当前 PP 树中 |
| 浏览图片翻页的不确定证据、确认后续行（D-07 子项） | `BrowseGoldenClosureTest`；见 [TEST-CONVERGENCE-BATCH3-20261130.md](../archive/testing/TEST-CONVERGENCE-BATCH3-20261130.md)，提交 `19ab9864023fe459537868f44668da3e59ae2f8e` | 已合并；原独立入口不在当前 PP 树中 |
| 私聊媒体账本的阈值、唯一收据、checkpoint、联系人隔离与持久恢复（D-03 子项） | `PrivateMessagesGoldenClosureTest`；见 [TEST-CONVERGENCE-BATCH3-20261130.md](../archive/testing/TEST-CONVERGENCE-BATCH3-20261130.md)，提交 `19ab9864023fe459537868f44668da3e59ae2f8e` | 已合并；原独立入口不在当前 PP 树中 |

### 当前提交验证

阶段二修复提交 `c2332bebc9bb0aa74e93e5ce95417204b3e5353e` 的 GitHub Actions 运行 `46481298013` 已完成。Architecture/resource gate、Unit tests and required business regressions、Freedom debug APK、OCR plugin debug APK、CodeQL 均为 `success`。这证明当前提交的现行测试和构建通过，不证明重建前所有 298 个删除文件的断言都已被逐条等价替代，也不替代真机复核。

### 尚未证明替代的边界与本批处置

D-02、D-03 中草稿/输入次序与 follow-up、D-04 招呼交替运行时、D-05/D-06 平台节点命中和导航准入、D-08 退役媒体入口、D-10 诊断证据生命周期等，不能仅凭三个黄金入口通过 CI 宣称全部接替。重建前的独立文件已在 PP 清理；旧源码可从恢复分支审计。对这些具体失败边界完成“旧断言 → 当前主入口/支撑断言 → 同一故障注入红测”映射前，本轮不再删除或合并任何当前文件，也不把未证明的边界标为已替代。

因此，本轮没有新增测试删除/合并。后续目标是从恢复分支选取仍与真实闭环相关、且主入口尚未保护的失败边界，逐批决定补入现有入口或恢复最小支撑测试。目标数量不作为删测依据；当前 41 个可执行入口已在 30–50 范围内，16 个共享辅助模块单独列账。
