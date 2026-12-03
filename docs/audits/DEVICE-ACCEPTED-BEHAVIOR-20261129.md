# PP 用户验收通过的业务行为基线 — 2026-11-29

本文件将用户明确接受的两份正常真机运行转为永久行为保护契约。不是故障台账，不将日志中的正常受控重试视为业务失败。原始 ZIP 不提交仓库；仅保留脱敏事件序号、行为次序、证据哈希和测试映射。未来不得因架构调整、优化或修复无关功能而删除、跳过或放宽这些测试。需要改变已验收业务结果时，须有用户明确授权，并追加等效或更强验证，不能重录期望掩盖退化。

> 现行证据说明（第七阶段 C）：本文的真机验收事实及业务契约继续有效；下方 2026-11-29 的具体测试类/方法为原验收时的历史映射，不等同当前 PP 的测试执行清单。历史测试可在固定 [旧测试保留基线](https://github.com/ttiaogou/FRDM/tree/5454508c90b1f979e42287edfafca2d1ffcdf43b) 追溯；现行执行与支撑边界见 [职责归属表](RESPONSIBILITY_MAP.md)、[最新检查点](AUDIT_CHECKPOINT.md) 及 [能力证据映射](../../tools/architecture/business_capability_evidence.json)。没有等效证据的场景保持待验，不重写原行为契约。

## 来源与边界

- A：Freedom-运行诊断与会话采集-20261129-150454-430.zip；SHA-256 `375788c2a396c04348a76bdfc3cc076757777bce25531014961554d00168102f`；诊断事件 6229，运行 291447ms，STOPPED，错误 0，队列丢弃/预算拒绝/日志写入失败均 0。
- B：Freedom-运行诊断与会话采集-20261129-150757-156.zip；SHA-256 `5bb1c90f047e4175ea968fe3f7391e18c845b7f936f9fa8f1fe8020d630e4edd`；诊断事件 1587，运行 83027ms，STOPPED，错误 0，队列丢弃/预算拒绝/日志写入失败均 0。
- 工程审计基线 PP `61e8908b13c85ba21094568ba6033fb0084f292f`；[完整 CI 46235033517](https://github.com/ttiaogou/FRDM/actions/runs/46235033517) success。ZIP 没有可核验的安装 APK Git SHA；不把源码基线冒充设备 APK 版本。
- 序号指各 ZIP 的 diagnostics/.../events.jsonl，不是时间轴行号；真实序号有间隙。A/B 仍有诊断 WARN 和专项取证容量限制，A 有节点树样本配额告警；业务由用户验收，不把采集质量告警清零或无关问题视为已解决。

## A — 两人配额与交替循环

| 设备证据（seq） | 必须保留的业务结果 |
| --- | --- |
| 137、514 | 启动三次稳定快照、搜索已读边界，再按从下至上处理；不以局部无未读代替整轮耗尽 |
| 652–735、1981–2063、4485–4570、5320–5407 | 点击头像不等于身份成功；资料页确认、ID 采集、原聊天返回/绑定完成后使用对应联系人上下文 |
| 1810–1845、2421–2457 | 两个独立发送完成事件，各自先保留收据、写账本、确认返回，再计 1/2、2/2；多段回复只计一人 |
| 2458、2463、2685、2736 | 达 2/2 后安全交接、保留旧游标；宿主页/资料卡原事务继续，顶部列表控件复核后进入招呼列表 |
| 2792–2851、3242–3274 | 招呼头像身份和原行二次校验，真实发送事实持久化、列表双新鲜确认后计 1/2 |
| 3444、3496、3498、3519 | 稳定纯视觉尾部无可信待回复文本：单行延期并返回，不伪造草稿/发送、不计成功；继续下一用户 |
| 3591–3619、3993–4027 | 下一位实际发送并安全返回后才计 2/2，触发 SAFE_SESSION_BOUNDARY，而非伪造遍历耗尽 |
| 4042、4046、4051–4054 | 双快照确认普通列表、保留遍历、唯一租约回归私聊；此时明确未读 7，继续运行，不进入低频空闲 |
| 4356、5192–5232、5983–6024、6204、6250 | 下一私聊 slice 再计 1/2、2/2；再次进入招呼卡片并进入列表。用户停止前没有完成第二个招呼 slice；不可补写未发生的成功 |

固定计数/交接轨迹：PRIVATE 1/2 → PRIVATE 2/2 → PRIVATE transfer → GREETINGS 1/2 → 无收据（视觉延期） → GREETINGS 2/2 → GREETINGS transfer → PRIVATE 1/2 → PRIVATE 2/2 → PRIVATE transfer。切换时重置已完成 slice，不重放旧收据，不清空未完成遍历。未达两人且真实耗尽/延期仍沿用既有独立安全交接，不把单次正常轨迹变成禁止合理提前交接的规则。

## B — 文本发送触发消息拦截的完整成功链路

| 设备证据（seq） | 必须保留的业务结果 |
| --- | --- |
| 386、674、1369–1373 | 边界、平台 ID、全部文本段确认；账本 imageDue=false、interceptionDue=true；继承私聊父租约进入唯一子事务，暂不计数 |
| 1375、1381、1391、1395–1401 | 原聊天→设置；已识别 OFF 设置行，但一次布局目标未稳定/派发 REJECTED；不得假定成功、提前返回、重发文本 |
| 1416–1430、1445–1464 | 受控退避后重新取当前窗口目标，派发完成不等于开关已开启；弹窗 OFF→ENABLE→ON 后才保持正向证明 |
| 1470–1494、1501–1514 | 确认设置 ON 后返回；首次返回 CANCELLED，保持原事务和已开启证明、重检后继续；暂时 UNKNOWN 只读等待 |
| 1532–1536、1545、1569 | 原聊天确认后才完成拦截、持久化 ENABLED、清除待恢复子事务；安全返回普通列表后计 1/2。没有第二次文本发送、没有提前进入招呼 |

保护的是结果和安全因果，不是固定窗口 ID、分辨率、坐标、实际延迟毫秒或运行中必须出现一次失败。重试次数可随现有策略变化，但不得破坏当前安全门禁、用旧目标派发、错误翻转已开开关、提前清账本或把一次回复当作两人。

## 永久可执行回归映射

以下测试通过现有 JUnit/架构 CI 执行，保留全部原断言。新测试和测试增量通过 R01 精确 blob 与历史逆向登记保护。

| 契约 | 实际测试路径/方法（生产类被调用） |
| --- | --- |
| 启动/边界 | `AiReplyObservationRuntimeTest.pageSelectedPrivateStartupRunsOriginalWorkAreaProofBeforeFirstGesture`、`PrivateMessagesUnreadBoundaryCoverageTest` 全类、`R02PrivateReturnTraceTest.restoredBottomToTopCursorRetainsProcessedRowAndNextCandidate` |
| 身份与原窗口回接 | `R02IdentityTraceTest.provisionalAndDuplicateNamesStayTransientUntilPlatformEvidence`、`AiReplyObservationRuntimeTest.identityReturnKeepsReceiptUntilSelectedChatIsIndependentlyVerified`、`verifiedGreetingAvatarProfileStaysInOwnedWorkflowAcrossDialogGeneration` |
| 读取/发送 | `R02MessageReadTraceTest`、`R02DraftInputTraceTest.orderedWritesReadsAndFixedDwellRemainUnchanged`、`AiReplyObservationRuntimeTest.r04cObservedVisitPersistsExactRequestBeforeSharedDraftAndConfirmation`、`greetingConfirmedSendArchivesFinalChatAndUsesOnlyGreetingSafeReturn`、`greetingCannotRequestBackUntilConfirmedSendIsDurablyRecorded` |
| 卡片/招呼入口与返回 | `L09BEntryNavigationRegressionTest`、`MomoSayHiCardListTapPolicyTest`、`MomoSayHiListReturnConfirmationPolicyTest`、`AiReplyObservationRuntimeTest.l10bHostThenVerifiedEntryCardKeepsOriginalNavigationAndEntersListOnce`、`l10bPendingRecoveryRequiresTwoSameCardSamplesThenResumesCardNotList` |
| 视觉延期 | `AiReplyObservationRuntimeTest.l08cGreetingStableVisualTailDefersWithoutDraftOrSendReceipt`，以及强化后的循环测试中无收据观察不增加配额 |
| 交替、配额、故障保留 | **强化** `AiReplyObservationRuntimeTest.l10cTwoCompleteSlicesCanAlternateAgainWithoutReplayingOldReceipts`：实际配额 owner、runtime、任务租约和返回调度，检查中间无收据观察、严格九项计数/转交轨迹、游标、再次导航；`pairedQuotaGreetingsTwoVerifiedReceiptsReturnWithoutTraversalExhaustion`、`l10cReadyPrivateReceiptCannotBeOverwrittenAndCheckpointFailureKeepsQuota`、`l10cSendControlRecoveryBlocksPrivateQuotaAndHandoffUntilResolved` |
| 消息拦截平台决策 | **新增** `DeviceAcceptedInterceptionTraceTest.rejectedControlAndCancelledReturnKeepOneParentAndProveOnBeforeCompletion`：真实 reconciliation policy、租约、写授权；模拟拒绝、UNKNOWN、正向证据、再次 BACK，唯一 ENABLE 和 COMPLETE。原 `MomoInterceptionRecoveryPolicyTest` 保留 |
| 消息拦截与回复/配额组合 | **新增** `AiReplyObservationRuntimeTest.deviceAcceptedInterceptionOnlySettlesOneReplyAfterOriginalChatAndInboxReturn`：真实 runtime、联系人账本、检查点、恢复及配额；控制平台 child 回调失败、错误聊天返回、正确返回、启动稳定采样、唯一发送确认及最终 1/2；原 `l07fCombinedChildRecoveryRejectsWrongReturnAndPreservesSingleSend` 等全部保留 |

## 验证边界

这是用户验收的真机轨迹与可执行回归契约，不是逐事件 Android 重放。测试使用现有 fake port/scheduler 模拟平台反馈；平台拦截测试执行真实策略与写授权，但不调用实际 Android AccessibilityNodeInfo/dispatchGesture，不能独立证明当前节点解析、画面坐标或 Android 手势在所有设备上有效。组合拦截用例以已验证详情续接作为入口，真实 A/B 为未读列表行入口（原有列表行测试单独保护）；配额循环直接提供已验证收据，发送、视觉延期、卡片、身份由对应真实生产组件测试独立覆盖。不能宣称完整 APK 端到端仿真。后续涉及节点、手势、身份、发送或配额的改动必须同时复测对应实际设备链路，比较上述业务结果。新 CI 结果以实际 Actions 为准；不改生产代码、原安全断言、CI 流程或原始手册。
