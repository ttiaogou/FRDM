# OBS R6-B — 审计证据完整性与基线增量核验

最终裁决：`R6_BLOCKED`。本记录不授权生产删除，不代表语义归属完成。

- 仓库：ttiaogou/FRDM
- 唯一写入分支：audit/build-wrapper-test-20261207-v2
- 审计历史源码基线：fe0b957bb6e327a322b9a339850e4df17013be19
- 本次构建源码基线：b16e26829b93ba841fd507adabaa6d1d4942438d
- 本次核验提交：24ec86bc3002fc9541f766f742aaaed00ef2f917
- 独立 Wrapper CI 47851944227：成功；六模块测试、原架构检查、业务与手势回归门禁、两个 debug APK 均通过。
- 原 CI 47851943751：架构、六模块测试、两个 APK 构建成功；CodeQL/正式发布依原分支条件跳过，不冒充通过。
- Wrapper artifact 16072344774；测试报告 16074586598；测试 APK 16073862349。
- 原始代码基线验证，不是剥离后验证。

## 1. 已证实的远程证据截断

对远程文本按 Git blob 格式重新计算 SHA-1，以下四个计算值均与远程树的 blob SHA 一致。因此截断警告本身属于已提交文件内容，不是本次读取的显示限制。

| 文件 | 已提交 blob SHA | 字节数 | 带 ID/路径的可见记录（含不完整行） |
|---|---|---:|---:|
| 02-coverage.tsv | 24019f3c4c72a661cde72e7cb95c5250805cb372 | 200110 | 177 |
| 03-components.tsv | 5fed083f8dc5d52982ab9de20a2aaa55483b5ca2 | 200117 | 763 |
| 04-dependencies.tsv | 25b541541202c4649461eafd3f174aed6c36e6bd | 200111 | 559 |
| 05-state-ownership.tsv | c8ae665c6927690841f8eaf27f3fa88cab2f324f | 200116 | 453 |

05 表仅见 427 条 O-S 和 26 条 R4-S；全部 4299 条原始 O-S 不在远程表中。06 表虽无截断标记，但存在不规则字段数量，必须修复格式并保留证据。01 基线 769 条完整。

## 2. 原始历史证据已从用户文件库 ZIP 恢复到本次工作容器

| 文件 | 完整历史记录数 | 恢复文件 Git blob SHA-1 |
|---|---:|---|
| 02-coverage.tsv（R1 返工 ZIP） | 470 | 061f4ed22f0da5111568b0c1cd398f8cff187cca |
| 03-components.tsv | 10140 | 20066beb723dd971b741c78315a9d43d0aad7eb6 |
| 04-dependencies.tsv | 1396 | 65ebee66cc5cff9bd7251db1c3d45bc1427d6b2c |
| 05-state-ownership.tsv | 4299 | c27b2bd0bb33e6484abd5243c7d9b85578c76b43 |

以上四个历史完整 blob 经 GitHub 读取返回 404。恢复包 FRDM-R6-B-recovered-evidence.zip 已生成，含原始 01/03/04/05/06、R1 的 02、SHA256 与行数清单，以及候选索引。未将大文件内容经截断文本通道上传。不得将旧备份直接覆盖新台账：必须按稳定 ID 合并当前有效 R2-S-001..036、R3-E-001..080、R4-S-001..026、R5/R6 记录，复查字段结构，检查后续 R1 增量。历史恢复不等于最新版本恢复。

## 3. 状态候选初次机械归并（非语义裁决）

4299/4299 个原始 O-S 锚点与原始 03 表源码行一一对应；分布于 191 个源码文件。所有原始候选 declaration/reader/writer 相同，owner 未确认，说明它们是召回行，不是 4299 个经过证明的真实状态对象。

| 语法线索 | 记录 |
|---|---:|
| val/var 声明候选 | 1260 |
| 函数声明行（不是状态声明本身） | 267 |
| 注释行 | 14 |
| 赋值或命名参数候选 | 1096 |
| 参数/属性片段 | 71 |
| 引用或其他表达式 | 1591 |
| 合计 | 4299 |

候选索引保留原 ID、path、line、blob、component ID、原始行证据及语法线索。所有语义归属仍待验证。按文件归组不等于按作用域或真实对象合并。不能从名称推断删除资格。

## 4. 当前源码已核实的阻塞对象

- MonitorStore.kt:178–262（blob 66a52caa6bf4cc8cb4391d871ae7426b887b32f8）：195 readiness、225 beginRun、240/254 finishRun 耦合实际运行授权、持久化提交、失败回滚及停止撤权。不得将诊断端口全部替换为无条件成功；必须区分独立安全契约和纯观测副作用。
- RunDiagnosticsManager.kt:234–237,349–350,381–384（blob a50b73c180a350a1b13da5fdbe66e2881f3eb9e6）：activeRun/finalizingRun/finalizationPending/initializationSucceeded 与运行准备度相连；需要拆分前后完整调用、消费者及生命周期证据。
- NodeSelectorDiagnosticsBuffer.kt:31–37,83–93（blob 3e42fe0996c10fd88dd8d8a9d41597ac8bf03b78）：单例有界记录和 droppedRecordCount，record/clear/export 同步。外部写入、清空和导出边界尚须按当前源码闭合。
- OcrPluginHost.kt:838–843（blob 55f57b8eb3db1aad59443c65d1ec19a334748528）：connectedService/deathRecipient/proxyGeneration/activeCallLeases 属于 Binder 连接与调用生命期候选，不能因诊断 relay 归类而整体移除。

## 5. 剥离验收状态

真实基线构建已通过；假设移除观测目录、外部调用替换、剥离后 Manifest/AIDL/IPC/资源/生成物、归档导出恢复、三条黄金闭环、全仓反向搜索、剥离后 APK 尚未执行。先恢复并校验完整台账，然后增量对账、真实状态语义归并和外部调用闭合。不修改生产代码，不修改测试/断言，不修改 PP-DEV。

## 6. 历史基线至测试源码基线的实际文件差异

GitHub compare：fe0b957bb6e327a322b9a339850e4df17013be19...b16e26829b93ba841fd507adabaa6d1d4942438d，ahead=7，差异记录 203。以下为实际路径变化清单（不等于语义审计完成）：

| 状态 | 当前路径 | 旧路径（如重命名） |
|---|---|---|
| modified | `app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt` | — |
| modified | `app/src/main/java/com/freedom/adapters/runtime/android/NearbyBrowseModeRuntimeAdapter.kt` | — |
| modified | `app/src/main/java/com/freedom/adapters/social/momo/AccountBrowseAndroidModels.kt` | — |
| modified | `app/src/main/java/com/freedom/adapters/social/momo/MomoChatNodeTreeDiagnosticInspector.kt` | — |
| modified | `app/src/main/java/com/freedom/adapters/social/momo/MomoChatPageInspector.kt` | — |
| modified | `app/src/main/java/com/freedom/adapters/social/momo/MomoChatRowCandidatePolicy.kt` | — |
| modified | `app/src/main/java/com/freedom/adapters/social/momo/MomoChatSampleDataMapper.kt` | — |
| modified | `app/src/main/java/com/freedom/adapters/social/momo/MomoChatSampleImageStore.kt` | — |
| modified | `app/src/main/java/com/freedom/adapters/social/momo/MomoChatSampleMetadataStore.kt` | — |
| modified | `app/src/main/java/com/freedom/adapters/social/momo/MomoChatSampleSessionListStore.kt` | — |
| modified | `app/src/main/java/com/freedom/adapters/social/momo/MomoChatSessionSampleStore.kt` | — |
| modified | `app/src/main/java/com/freedom/adapters/social/momo/MomoChatTextContainerPolicy.kt` | — |
| modified | `app/src/main/java/com/freedom/adapters/social/momo/MomoConversationFilterEvidenceParser.kt` | — |
| modified | `app/src/main/java/com/freedom/adapters/social/momo/MomoGesturePageReadinessInspector.kt` | — |
| modified | `app/src/main/java/com/freedom/adapters/social/momo/MomoImageSendTransactionController.kt` | — |
| modified | `app/src/main/java/com/freedom/adapters/social/momo/MomoInterceptionRecoveryPolicy.kt` | — |
| modified | `app/src/main/java/com/freedom/adapters/social/momo/MomoNodeTreeCapturePriorityPolicy.kt` | — |
| modified | `app/src/main/java/com/freedom/adapters/social/momo/MomoPageInspector.kt` | — |
| modified | `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiProfile.kt` | — |
| modified | `app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt` | — |
| modified | `app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapterComponents.kt` | — |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsAdmissionDiagnostic.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoReceivedGreetingsAdmissionDiagnostic.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsAvatarTargetPolicy.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiAvatarTargetPolicy.kt` |
| added | `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsCardDeckFacts.kt` | — |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsEntryPositionMemory.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoReceivedGreetingsEntryPositionMemory.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsEntrySearchController.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoReceivedGreetingsEntrySearchController.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsEntryTapPolicy.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoReceivedGreetingsEntryTapPolicy.kt` |
| added | `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsEntryViewportEvidence.kt` | — |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsIdentityFingerprintPolicy.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiIdentityFingerprintPolicy.kt` |
| added | `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsNavigationEvidencePolicy.kt` | — |
| added | `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsReturnTargetPolicy.kt` | — |
| added | `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsRowNavigationDiagnostics.kt` | — |
| added | `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsWorkflow.kt` | — |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiAccessibilityInspector.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiAccessibilityInspector.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiActiveCardResolver.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiActiveCardResolver.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiAutonomousBrowseController.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiAutonomousBrowseController.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiCardListTapPolicy.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiCardListTapPolicy.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiListSnapshotCoordinator.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiListSnapshotCoordinator.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiListSnapshotRecoveryPolicy.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiListSnapshotRecoveryPolicy.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiNavigationFlowController.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiNavigationFlowController.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiNicknameClickHitPolicy.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiNicknameClickHitPolicy.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiRowClickHitPolicy.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiRowClickHitPolicy.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiRunGenerationGuard.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiRunGenerationGuard.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiTapReadinessPolicy.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiTapReadinessPolicy.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiTraversalCheckpointStore.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiTraversalCheckpointStore.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiTraversalState.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiTraversalState.kt` |
| added | `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/sample/MomoReceivedGreetingsSampleMapper.kt` | — |
| added | `app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/sample/MomoReceivedGreetingsSampleRecorder.kt` | — |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/navigation/MomoCompletionBackRetryGate.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoCompletionBackRetryGate.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/navigation/MomoNavigationController.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoNavigationController.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/navigation/MomoNavigationEvidenceInspector.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiNavigationEvidenceInspector.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/navigation/MomoReturnStabilityConfirmationPolicy.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiListReturnConfirmationPolicy.kt` |
| added | `app/src/main/java/com/freedom/adapters/social/momo/shared/page/MomoReceivedGreetingsSurfaceFingerprint.kt` | — |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/popup/MomoPopupCandidatePolicy.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoPopupCandidatePolicy.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/popup/MomoPopupClosePolicy.kt` | `app/src/main/java/com/freedom/adapters/accessibility/android/AccountBrowsePopupExecutor.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/popup/MomoPopupInspector.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoPopupInspector.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/popup/MomoPopupSafetyRetryPolicy.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoPopupSafetyRetryPolicy.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/popup/MomoPopupScanDepthPolicy.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoPopupScanDepthPolicy.kt` |
| added | `app/src/main/java/com/freedom/adapters/social/momo/shared/popup/PopupInspection.kt` | — |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/profile/MomoAvatarClickTransactionState.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoAvatarClickTransactionState.kt` |
| added | `app/src/main/java/com/freedom/adapters/social/momo/shared/profile/MomoDetailIdentityCaptureContracts.kt` | — |
| added | `app/src/main/java/com/freedom/adapters/social/momo/shared/profile/MomoIdentityAnchorPolicy.kt` | — |
| added | `app/src/main/java/com/freedom/adapters/social/momo/shared/profile/MomoIdentityProfileTransaction.kt` | — |
| added | `app/src/main/java/com/freedom/adapters/social/momo/shared/profile/MomoIdentityTapTarget.kt` | — |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/profile/MomoIdentityVerificationResult.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoIdentityVerificationResult.kt` |
| added | `app/src/main/java/com/freedom/adapters/social/momo/shared/profile/MomoInboxIdentityCaptureState.kt` | — |
| added | `app/src/main/java/com/freedom/adapters/social/momo/shared/profile/MomoPersonalProfileContract.kt` | — |
| added | `app/src/main/java/com/freedom/adapters/social/momo/shared/profile/MomoPersonalProfileProjection.kt` | — |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/profile/MomoPlatformIdentityParser.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiPlatformIdentityParser.kt` |
| added | `app/src/main/java/com/freedom/adapters/social/momo/shared/profile/MomoProfileCapture.kt` | — |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/profile/MomoProfileDeferredRetryGate.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiProfileDeferredRetryGate.kt` |
| added | `app/src/main/java/com/freedom/adapters/social/momo/shared/profile/MomoProfileDistanceEvidence.kt` | — |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/profile/MomoProfileScrollPolicy.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiProfileScrollPolicy.kt` |
| added | `app/src/main/java/com/freedom/adapters/social/momo/shared/profile/MomoProfileTransactionTiming.kt` | — |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/read/MomoChatMessageDirectionPolicy.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoChatMessageDirectionPolicy.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/read/MomoChatMessageOcrProcessor.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoChatMessageOcrProcessor.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/read/MomoChatMessageReadStatusPolicy.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoChatMessageReadStatusPolicy.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/read/MomoChatMessageReader.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoChatMessageReader.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/read/MomoChatMessageTextEvidencePolicy.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoChatMessageTextEvidencePolicy.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/read/MomoChatOcrCandidateMapper.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoChatOcrCandidateMapper.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/read/MomoChatOcrResult.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoChatOcrResult.kt` |
| added | `app/src/main/java/com/freedom/adapters/social/momo/shared/read/MomoMessageAdapterComponents.kt` | — |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/read/MomoOcrCropGeometry.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoOcrCropGeometry.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/read/MomoOcrQualityPolicy.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoOcrQualityPolicy.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/read/MomoOcrSampleMetrics.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoOcrSampleMetrics.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/read/MomoOcrTextProjector.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoOcrTextProjector.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/read/MomoOcrVisualSymbolGuard.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoOcrVisualSymbolGuard.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/read/OcrBatchAdmissionGate.kt` | `app/src/main/java/com/freedom/adapters/social/momo/OcrBatchAdmissionGate.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/reply/MomoDraftInputController.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoDraftInputController.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/reply/MomoDraftTransactionController.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoDraftTransactionController.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/reply/MomoSendControlEligibility.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoSendControlEligibility.kt` |
| added | `app/src/main/java/com/freedom/adapters/social/momo/shared/sample/MomoSampleRunScope.kt` | — |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/session/MomoChatListSessionExtractor.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoChatListSessionExtractor.kt` |
| renamed | `app/src/main/java/com/freedom/adapters/social/momo/shared/session/MomoChatListSessionPolicy.kt` | `app/src/main/java/com/freedom/adapters/social/momo/MomoChatListSessionPolicy.kt` |
| modified | `app/src/main/java/com/freedom/app/AppCompositionRoot.kt` | — |
| modified | `app/src/main/java/com/freedom/data/RunDiagnosticsManager.kt` | — |
| modified | `app/src/main/java/com/freedom/data/RunEventRollingStore.kt` | — |
| modified | `app/src/main/java/com/freedom/data/RunIncidentEvidenceStore.kt` | — |
| renamed | `app/src/main/java/com/freedom/data/social/momo/receivedgreetings/MomoSayHiTraversalCheckpointDataStore.kt` | `app/src/main/java/com/freedom/data/social/momo/MomoSayHiTraversalCheckpointDataStore.kt` |
| renamed | `app/src/main/java/com/freedom/data/social/momo/receivedgreetings/ReceivedGreetingsSendReturnDataStore.kt` | `app/src/main/java/com/freedom/data/social/momo/ReceivedGreetingsSendReturnDataStore.kt` |
| modified | `app/src/test/java/com/freedom/adapters/social/momo/MomoBrowsePageEvidenceProtectionTest.kt` | — |
| modified | `app/src/test/java/com/freedom/adapters/social/momo/MomoIdentityProfileRecoveryTest.kt` | — |
| modified | `app/src/test/java/com/freedom/adapters/social/momo/MomoPageObservationProtectionTest.kt` | — |
| modified | `app/src/test/java/com/freedom/adapters/social/momo/MomoPrivateFollowUpRecoveryTest.kt` | — |
| modified | `app/src/test/java/com/freedom/adapters/social/momo/MomoReceivedGreetingsProtectionTest.kt` | — |
| modified | `app/src/test/java/com/freedom/application/runtime/RunSessionLifecycleProtectionTest.kt` | — |
| modified | `app/src/test/java/com/freedom/data/RunDiagnosticsStabilityTest.kt` | — |
| modified | `app/src/test/java/com/freedom/ocr/OcrProtectionTest.kt` | — |
| modified | `business/src/main/kotlin/com/freedom/features/accountbrowse/ports/SocialBrowsePort.kt` | — |
| modified | `business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt` | — |
| modified | `business/src/main/kotlin/com/freedom/features/aireply/AiReplyPageEvidence.kt` | — |
| modified | `business/src/main/kotlin/com/freedom/features/aireply/AiReplyPageObservationSemantics.kt` | — |
| modified | `business/src/main/kotlin/com/freedom/features/aireply/PrivateMessageCandidateEvidence.kt` | — |
| modified | `business/src/main/kotlin/com/freedom/features/aireply/PrivateMessagesTaskController.kt` | — |
| modified | `business/src/main/kotlin/com/freedom/features/aireply/PrivateMessagesTaskExecutor.kt` | — |
| modified | `business/src/main/kotlin/com/freedom/features/aireply/PrivateMessagesTraversalTaskExecutor.kt` | — |
| modified | `business/src/main/kotlin/com/freedom/features/aireply/ai/ReplyTaskRepository.kt` | — |
| renamed | `business/src/main/kotlin/com/freedom/features/aireply/integration/paired/AiReplyTaskOwnership.kt` | `business/src/main/kotlin/com/freedom/features/aireply/AiReplyTaskOwnership.kt` |
| renamed | `business/src/main/kotlin/com/freedom/features/aireply/integration/paired/CrossTaskGreetingsHandoffRetryGate.kt` | `business/src/main/kotlin/com/freedom/features/aireply/CrossTaskGreetingsHandoffRetryGate.kt` |
| modified | `business/src/main/kotlin/com/freedom/features/aireply/policy/AiReplyPolicyRegistry.kt` | — |
| modified | `business/src/main/kotlin/com/freedom/features/aireply/policy/PrivateMessagesPolicy.kt` | — |
| modified | `business/src/main/kotlin/com/freedom/features/aireply/policy/TaskPolicy.kt` | — |
| modified | `business/src/main/kotlin/com/freedom/features/aireply/ports/ChatPagePort.kt` | — |
| modified | `business/src/main/kotlin/com/freedom/features/aireply/ports/ChatSessionManagementPolicy.kt` | — |
| added | `business/src/main/kotlin/com/freedom/features/aireply/privatemessages/PrivateMessageSessionSelectionPolicy.kt` | — |
| renamed | `business/src/main/kotlin/com/freedom/features/aireply/privatemessages/recovery/ChatDetailRecoveryRouteAdapter.kt` | `business/src/main/kotlin/com/freedom/features/aireply/ChatDetailRecoveryRouteAdapter.kt` |
| renamed | `business/src/main/kotlin/com/freedom/features/aireply/privatemessages/recovery/MessageListCheckpointVerification.kt` | `business/src/main/kotlin/com/freedom/features/aireply/MessageListCheckpointVerification.kt` |
| renamed | `business/src/main/kotlin/com/freedom/features/aireply/privatemessages/recovery/MessageListRecoveryRouteAdapter.kt` | `business/src/main/kotlin/com/freedom/features/aireply/MessageListRecoveryRouteAdapter.kt` |
| renamed | `business/src/main/kotlin/com/freedom/features/aireply/privatemessages/recovery/PrivateMessagesRecoveryCheckpointAdapter.kt` | `business/src/main/kotlin/com/freedom/features/aireply/PrivateMessagesRecoveryCheckpointAdapter.kt` |
| added | `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/GreetingReplySource.kt` | — |
| renamed | `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ReceivedGreetingsChatEvidence.kt` | `business/src/main/kotlin/com/freedom/features/aireply/ReceivedGreetingsChatEvidence.kt` |
| added | `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ReceivedGreetingsEntryBoundaryPolicy.kt` | — |
| renamed | `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ReceivedGreetingsTaskController.kt` | `business/src/main/kotlin/com/freedom/features/aireply/ReceivedGreetingsTaskController.kt` |
| renamed | `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ReceivedGreetingsTaskExecutor.kt` | `business/src/main/kotlin/com/freedom/features/aireply/ReceivedGreetingsTaskExecutor.kt` |
| renamed | `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ReceivedGreetingsTaskFlowController.kt` | `business/src/main/kotlin/com/freedom/features/aireply/ReceivedGreetingsTaskFlowController.kt` |
| renamed | `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/observation/MomoReceivedGreetingsPageRecognizer.kt` | `business/src/main/kotlin/com/freedom/features/aireply/MomoReceivedGreetingsPageRecognizer.kt` |
| renamed | `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/observation/ReceivedGreetingsPageArrivalWatcher.kt` | `business/src/main/kotlin/com/freedom/features/aireply/ReceivedGreetingsPageArrivalWatcher.kt` |
| renamed | `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/policy/ReceivedGreetingsPolicy.kt` | `business/src/main/kotlin/com/freedom/features/aireply/policy/ReceivedGreetingsPolicy.kt` |
| renamed | `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ports/MomoSayHiTraversalCheckpointRepository.kt` | `business/src/main/kotlin/com/freedom/features/aireply/ports/MomoSayHiTraversalCheckpointRepository.kt` |
| added | `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ports/ReceivedGreetingsPagePort.kt` | — |
| renamed | `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ports/ReceivedGreetingsSendReturnJournal.kt` | `business/src/main/kotlin/com/freedom/features/aireply/ports/ReceivedGreetingsSendReturnJournal.kt` |
| renamed | `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/recovery/ReceivedGreetingsCheckpointVerification.kt` | `business/src/main/kotlin/com/freedom/features/aireply/ReceivedGreetingsCheckpointVerification.kt` |
| renamed | `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/recovery/ReceivedGreetingsRecoveryCheckpointAdapter.kt` | `business/src/main/kotlin/com/freedom/features/aireply/ReceivedGreetingsRecoveryCheckpointAdapter.kt` |
| renamed | `business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/recovery/ReceivedGreetingsRecoveryRouteAdapter.kt` | `business/src/main/kotlin/com/freedom/features/aireply/ReceivedGreetingsRecoveryRouteAdapter.kt` |
| renamed | `business/src/main/kotlin/com/freedom/features/aireply/shared/read/AiReplyPageReadCoordinator.kt` | `business/src/main/kotlin/com/freedom/features/aireply/AiReplyPageReadCoordinator.kt` |
| renamed | `business/src/main/kotlin/com/freedom/features/aireply/shared/read/AiReplyStartupReadinessCoordinator.kt` | `business/src/main/kotlin/com/freedom/features/aireply/AiReplyStartupReadinessCoordinator.kt` |
| renamed | `business/src/main/kotlin/com/freedom/features/aireply/shared/read/ChatMessageReadCoordinator.kt` | `business/src/main/kotlin/com/freedom/features/aireply/ChatMessageReadCoordinator.kt` |
| renamed | `business/src/main/kotlin/com/freedom/features/aireply/shared/read/ChatMessageReadEvidence.kt` | `business/src/main/kotlin/com/freedom/features/aireply/ChatMessageReadEvidence.kt` |
| renamed | `business/src/main/kotlin/com/freedom/features/aireply/shared/read/MomoPageObservationCoordinator.kt` | `business/src/main/kotlin/com/freedom/features/aireply/MomoPageObservationCoordinator.kt` |
| renamed | `business/src/main/kotlin/com/freedom/features/aireply/shared/recovery/AndroidRecoveryExecutionGate.kt` | `business/src/main/kotlin/com/freedom/features/aireply/AndroidRecoveryExecutionGate.kt` |
| renamed | `business/src/main/kotlin/com/freedom/features/aireply/shared/recovery/CheckpointVerificationWiring.kt` | `business/src/main/kotlin/com/freedom/features/aireply/CheckpointVerificationWiring.kt` |
| renamed | `business/src/main/kotlin/com/freedom/features/aireply/shared/recovery/PageRecoveryVerificationGate.kt` | `business/src/main/kotlin/com/freedom/features/aireply/PageRecoveryVerificationGate.kt` |
| renamed | `business/src/main/kotlin/com/freedom/features/aireply/shared/reply/AiReplyDraftCoordinator.kt` | `business/src/main/kotlin/com/freedom/features/aireply/ai/AiReplyDraftCoordinator.kt` |
| added | `business/src/main/kotlin/com/freedom/features/aireply/shared/reply/ReplyOriginPolicy.kt` | — |
| added | `business/src/main/kotlin/com/freedom/features/aireply/shared/reply/ReplySourceEvidence.kt` | — |
| added | `business/src/main/kotlin/com/freedom/features/aireply/shared/session/ChatWindowEvidence.kt` | — |
| added | `business/src/main/kotlin/com/freedom/features/aireply/shared/task/AiReplyTaskLeaseOwner.kt` | — |
| added | `business/src/main/kotlin/com/freedom/features/aireply/shared/task/AiReplyTaskLeasePort.kt` | — |
| modified | `business/src/main/kotlin/com/freedom/features/nearbybrowse/NearbyBrowseRuntime.kt` | — |
| added | `business/src/main/kotlin/com/freedom/features/shared/personalvisit/PersonalDynamicVisit.kt` | — |
| added | `business/src/main/kotlin/com/freedom/features/shared/personalvisit/PersonalVisitContracts.kt` | — |
| added | `business/src/main/kotlin/com/freedom/features/shared/popup/PopupEvidence.kt` | — |
| modified | `business/src/test/kotlin/com/freedom/features/accountbrowse/BrowseGoldenClosureTest.kt` | — |
| modified | `business/src/test/kotlin/com/freedom/features/aireply/AiReplyObservationRuntimeProtectionTest.kt` | — |
| modified | `business/src/test/kotlin/com/freedom/features/aireply/BusinessMessageSessionProtectionTest.kt` | — |
| modified | `business/src/test/kotlin/com/freedom/features/aireply/BusinessPageObservationProtectionTest.kt` | — |
| modified | `business/src/test/kotlin/com/freedom/features/aireply/BusinessRecoveryAdmissionProtectionTest.kt` | — |
| modified | `business/src/test/kotlin/com/freedom/features/aireply/BusinessTaskAuthorityProtectionTest.kt` | — |
| modified | `business/src/test/kotlin/com/freedom/features/aireply/PrivateMessagesGoldenClosureTest.kt` | — |
| modified | `business/src/test/kotlin/com/freedom/features/aireply/ReceivedGreetingsGoldenClosureTest.kt` | — |
| modified | `business/src/test/kotlin/com/freedom/features/aireply/ai/AiReplyDecisionAndDraftProtectionTest.kt` | — |
| modified | `business/src/test/kotlin/com/freedom/features/aireply/ai/BusinessOcrContextProtectionTest.kt` | — |
| modified | `business/src/test/kotlin/com/freedom/features/aireply/ai/BusinessReplyLedgerProtectionTest.kt` | — |
| modified | `business/src/test/kotlin/com/freedom/features/aireply/domain/contact/BusinessContactLedgerProtectionTest.kt` | — |
| modified | `business/src/test/kotlin/com/freedom/features/recovery/BusinessRecoveryProtectionTest.kt` | — |
| modified | `docs/tasks/active/BIR-01-ACCEPTANCE-MATRIX.tsv` | — |
| modified | `docs/tasks/active/BIR-01-LEGACY-RETIREMENT.tsv` | — |
| modified | `docs/tasks/active/BIR-01-R2-04-SYMBOL-DISPOSITION.tsv` | — |
| modified | `docs/tasks/active/BIR-01-R2-05-SYMBOL-DISPOSITION.tsv` | — |
| modified | `docs/tasks/active/BIR-01-R2-07-EXCLUSIVE-TARGETS.tsv` | — |
| modified | `docs/tasks/active/BIR-01-R2-08-IMPLEMENTATION-TASK.md` | — |
| added | `docs/tasks/active/observation-physical-isolation/01-baseline.tsv` | — |
| added | `docs/tasks/active/observation-physical-isolation/02-coverage.tsv` | — |
| added | `docs/tasks/active/observation-physical-isolation/03-components.tsv` | — |
| added | `docs/tasks/active/observation-physical-isolation/04-dependencies.tsv` | — |
| added | `docs/tasks/active/observation-physical-isolation/05-state-ownership.tsv` | — |
| added | `docs/tasks/active/observation-physical-isolation/06-candidates.tsv` | — |
| added | `docs/tasks/active/observation-physical-isolation/07-audit-summary.md` | — |
| added | `docs/tasks/active/observation-physical-isolation/AUDIT-PROTOCOL.md` | — |
| added | `docs/tasks/active/observation-physical-isolation/R1-review-report.md` | — |
| added | `docs/tasks/active/observation-physical-isolation/verification.txt` | — |
| added | `docs/tasks/active/observation-physical-isolation/verify-audit.py` | — |
| modified | `tools/architecture/business_capability_evidence.json` | — |
| modified | `tools/architecture/pp_r01_contracts.json` | — |
| modified | `tools/architecture/test_ai_boundaries.py` | — |
| modified | `tools/architecture/test_entry_authorization.py` | — |
| modified | `tools/architecture/test_gesture_safety.py` | — |
| modified | `tools/architecture/test_lifecycle_recovery.py` | — |
| modified | `tools/architecture/test_module_boundaries.py` | — |
| modified | `tools/architecture/test_observability.py` | — |
| modified | `tools/architecture/test_page_observation.py` | — |
| modified | `tools/architecture/test_responsibility_ownership.py` | — |
| modified | `tools/architecture/verify_boundaries.py` | — |
