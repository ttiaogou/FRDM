# R1｜全仓实际职责核实审核包

- 固定基线：`fe0b957bb6e327a322b9a339850e4df17013be19`
- 生产范围：470 个文件
- 当前状态：`IN_PROGRESS_REWORK`
- 本报告不是 R1 完工报告。

## 当前分层

| 状态 | 数量 | 含义 |
|---|---:|---|
| `R1_SEMANTIC_REVIEWED` | 18 | Work 已阅读源码控制流并写入实际职责与源码锚点 |
| `R1_REWORKED_STATIC` | 314 | 仅结构级结果，未作为 R1 完成证据 |
| `R1_NEEDS_MANUAL` | 138 | 尚未完成模型语义阅读 |

## 已完成语义阅读文件

### `app/src/main/java/com/freedom/MainActivity.kt`

MainActivity 是 Android 配置/控制 UI 宿主，不是观测系统 owner。它从 FreedomApplication 取得 monitorRepository、diagnostics、sampleArchivePort 等依赖，负责配置页、权限/浮窗/无障碍/OCR 管理、独立 OCR 测试和样本导出 UI。onCreate 恢复中断 sample runs；OCR 预检监听把诊断文本写入 display log；独立 OCR 测试通过 diagnostics.begin/record/finishOcrTest 记录测试证据；样本导出只负责 UI 事务和 picker 生命周期，实际归档由 injected port 执行。观测结果主要作为展示、测试证据和导出输入，不在该文件内决定业务回复/导航。证据：MainActivity:61-91, 164-281, 447-520, 1140-1429。

### `app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityEventPipeline.kt`

AndroidAccessibilityEventPipeline 是 Android 无障碍事件的同步归一化、路由和统一入口派发器。它将原始 AccessibilityEvent 转成 AccessibilityEventEnvelope，区分全局触摸、目标包、外部包和忽略事件；窗口状态事件先通知窗口证据，附近模式更新输入来源分类，随后把事件交给统一 accessibility entry。AccountBrowse 在日志去重前消费目标事件；AI click-source 只携带短期导航来源证据；AI 模式的全局触摸明确只记录并丢弃，不驱动任务。appendLog 和 onDuplicateSuppressed 是观测/诊断副作用，但路由结果和统一入口派发直接决定业务事件是否可见。证据：AndroidAccessibilityEventPipeline.kt:19-59,72-155,156-292。

### `app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityGateway.kt`

AndroidAccessibilityGateway 是 Android 无障碍平台能力的统一适配器：读取当前/目标窗口和节点树，生成 WindowRef/TreeSnapshot，检查页面 readiness，执行全局动作、手势、输入和目标窗口操作，并维护 windowGeneration。它把 UiWriteAuthorization、目标页面 readiness、代次和当前窗口检查放在实际写操作前；同时提供截图、节点诊断和 readiness diagnostic 回调。诊断锁与lastRootDiagnostic只负责去重/记录，不拥有业务页面状态；但返回的 readiness、窗口当前性和写授权结果直接决定业务动作是否派发。证据：AndroidAccessibilityGateway.kt:62-128,138-360,391-596,618-761。

### `app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt`

AndroidAccountBrowseWorkflow 是附近/动态浏览业务的主适配工作流，持有浏览阶段、session、generation、手势请求、弹窗和恢复任务状态。它通过 SocialBrowsePort读取页面/动态/弹窗事实，使用导航/滚动/弹窗执行器派发动作，并用 PageObservationCoordinator、checkpoint、recovery schedule和UnifiedRecoveryTransactionManager处理页面暂态与恢复。onDiagnosticLog/onCycleDiagnostic提供观测输出，但页面确认、动作回执、Back返回确认和继续遍历由该工作流裁决；观测结果中的窗口/代次/稳定样本会参与安全业务门禁。证据：AndroidAccountBrowseWorkflow.kt:65-139,505-598,680-930,1088-1378,1464-1600。

### `app/src/main/java/com/freedom/adapters/accessibility/android/AndroidScreenshotCaptureCoordinator.kt`

AndroidScreenshotCaptureCoordinator 负责通过 AccessibilityService 获取当前显示/目标窗口截图，并管理限流、主线程派发、超时、一次性回调、overlay隐藏租约和 Bitmap/HardwareBuffer释放。它先校验targetPackage与activityClass，再取得截图；目标窗口可用时使用窗口截图，否则使用整屏截图。失败只触发一次受限重试并回调null，不直接改变业务状态；OCR/Incident等调用方决定null的业务含义。AndroidScreenshotFrame.close 释放可见性租约，调用方拥有frame生命周期。证据：AndroidScreenshotCaptureCoordinator.kt:10-71,73-178,180-228。

### `app/src/main/java/com/freedom/adapters/accessibility/android/AndroidUsageActivityEvidenceReader.kt`

AndroidUsageActivityEvidenceReader 只读取当前目标包的Activity/窗口生命周期证据，不读取消息文本、节点内容或业务身份。优先复核同一windowId/generation的真实无障碍Activity事件；否则在有Usage Access且Android版本允许时读取有限时间窗口内的UsageEvents，按RESUMED/PAUSED/STOPPED推导当前Activity。任何窗口、代次、包名变化都返回Pending而非猜测Activity。ActivityIdentityProbeResult.Proven仅提供只读证据，不直接授权动作。证据：AndroidUsageActivityEvidenceReader.kt:8-71,80-174,176-215。

### `app/src/main/java/com/freedom/adapters/accessibility/android/AndroidWindowContextTracker.kt`

AndroidWindowContextTracker 持有当前Activity与dialog窗口的短期平台证据，并将Activity绑定到精确windowId/generation。它只允许同窗口、有效代次读取activityForWindow；platformRecoveryCandidate只能提供同窗口的历史事件候选，restorePlatformActivity必须由外部恢复协调器先接受实时样本后调用。窗口转场清除恢复绑定，dialog.h只作为对话框线索，不替代页面Activity，也不产生动作授权。证据：AndroidWindowContextTracker.kt:5-45,48-91,93-150。

### `app/src/main/java/com/freedom/adapters/accessibility/android/MonitorOverlay.kt`

MonitorOverlay 是悬浮日志/控制浮层的生命周期与窗口适配器，负责附加launcher/menu窗口、拖动/点击、权限和前后台可见性、浮动按钮持久位置、触摸穿透及健康重挂。它通过 repository读取开关/位置，通过 ObservationVisibilityLeaseRegistry在截图或OCR期间暂时隐藏浮层，租约释放后恢复原可见状态；隐藏租约是截图可用性的观测辅助状态，但不持有业务运行授权。浮层点击可发出停止运行或打开导出等控制意图，因此其控制事件会进入业务/导出入口。证据：MonitorOverlay.kt:47-198,223-369,507-620,709-802。

### `app/src/main/java/com/freedom/adapters/accessibility/android/NodeBoundsHighlightOverlay.kt`

NodeBoundsHighlightOverlay 是节点诊断可视化工具，不是节点识别器或业务动作入口。它把已捕获的节点快照/边界显示为非交互或交互式覆盖层，支持节点选择、祖先/布局边界、搜索、区域框选、代码片段复制和窗口切换；clear/dispose负责WindowManager和Runnable资源释放。交互菜单产生的是诊断/开发操作，不直接执行业务手势；AndroidScreenshotCaptureCoordinator在截图前明确清除它，避免诊断矩形进入证据。证据：NodeBoundsHighlightOverlay.kt:47-178,178-375,394-726,797-875。

### `app/src/main/java/com/freedom/adapters/ai/OpenAiCompatibleAiModelTransport.kt`

OpenAiCompatibleAiModelTransport 负责构造并发送 OpenAI-compatible HTTP chat completion 请求，解析choices/content/usage并返回AiModelResult。AiModelHttpCallTrace记录阶段、HTTP状态和安全错误信息；AiContextWireDiagnostics对请求消息做脱敏、摘要/哈希和诊断事件记录，不能替代模型请求或改变网络结果。execute的Result<T>承载真实网络成功/失败，调用方可能据此决定是否生成回复；诊断sink/log只提供观测副作用。MiniJson是该传输文件内的序列化解析辅助。证据：OpenAiCompatibleAiModelTransport.kt:20-79,86-177,179-281。

### `app/src/main/java/com/freedom/adapters/social/momo/MomoChatListSessionExtractor.kt`

负责从陌陌收件箱节点树识别列表、行容器、可见范围、未读证据和私聊候选，输出ChatListCandidateSnapshot及截断/滚动/无效边界事实；不写入业务状态。证据：MomoChatListSessionExtractor.kt:20-42,101-185,199-365。

### `app/src/main/java/com/freedom/adapters/social/momo/MomoChatListSessionPolicy.kt`

负责收件箱候选的纯策略计算：文本来源优先级、头像指纹冲突、边界/viewport关系、未读标记合并和私聊/系统行分类；是业务选择规则而非观测存储。证据：MomoChatListSessionPolicy.kt:67-155,242-469,499-596。

### `app/src/main/java/com/freedom/adapters/social/momo/MomoChatMessageDirectionPolicy.kt`

根据消息行同根节点、祖先资源ID和头像容器标记解析收发方向，遇冲突返回未知；不读取外部状态、不执行动作。证据：MomoChatMessageDirectionPolicy.kt:8-48,62-148。

### `app/src/main/java/com/freedom/adapters/social/momo/MomoChatMessageOcrProcessor.kt`

编排聊天截图获取、目标裁剪、OCR请求、识别复用、超时/取消、样本和OCR review证据写入；通过request-current/generation检查丢弃过期结果，输出OCR结果供消息读取流程消费。OCR失败和诊断通过回调记录，但识别结果会影响消息可读性。证据：MomoChatMessageOcrProcessor.kt:54-154,157-276,277-455,576-705。

### `app/src/main/java/com/freedom/adapters/social/momo/MomoChatMessageReader.kt`

读取聊天详情消息列表，扫描可见尾部行，提取文本/描述/结构/方向/坐标和OCR目标，解析为ChatMessageBatch；applyOcrResults把异步OCR结果合并回消息批次并计算读取状态。它提供消息事实，不负责回复或计数。证据：MomoChatMessageReader.kt:36-109,109-309,351-456。

### `app/src/main/java/com/freedom/adapters/social/momo/MomoChatNodeTreeDiagnosticInspector.kt`

对聊天根节点做有预算的BFS诊断扫描，收集节点属性、消息列表/招呼行证据和完整AccessibilityTreeSnapshot；达到节点、深度或时间预算时显式标记truncated。只生成诊断快照，不做页面业务裁决。证据：MomoChatNodeTreeDiagnosticInspector.kt:12-33,41-120,207-249。

### `app/src/main/java/com/freedom/adapters/social/momo/MomoChatPageInspector.kt`

对陌陌页面节点树进行有预算扫描，提取聊天页/列表页结构、输入框、消息列表、标签、返回、头像、搜索和结构指纹证据；输出MomoChatPageInspection供页面分类和动作门禁消费。它不发送消息，但其ready/fingerprint结果影响业务页面确认。证据：MomoChatPageInspector.kt:21-92,99-370。

### `app/src/main/java/com/freedom/adapters/social/momo/MomoChatPageModels.kt`

定义聊天页面契约、页面类型、结构信号、节点证据和inspection结果，并实现稳定聊天详情指纹匹配与页面分类；属于页面事实契约/策略，不是观测持久化。证据：MomoChatPageModels.kt:14-183,202-369。

## 尚未完成语义阅读的文件

- `app/src/main/java/com/freedom/adapters/accessibility/android/AccountBrowsePopupExecutor.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/AccountBrowseAndroidModels.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/MomoChatSessionSampleStore.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/MomoDynamicCardSelector.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/MomoDynamicDetailFingerprintPolicy.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/MomoFeedGestureController.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/MomoImageSendEvidenceInspector.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/MomoInterceptionRecoveryPolicy.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/MomoNavigationController.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/MomoOcrVisualSymbolGuard.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/MomoPageInspector.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/MomoPopupInspector.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/MomoPrivateFollowUpController.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/MomoReceivedGreetingsEntryPositionMemory.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/MomoReceivedGreetingsEntrySearchController.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/MomoReceivedGreetingsEntryTapPolicy.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiAccessibilityInspector.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiCardListTapPolicy.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiListSnapshotRecoveryPolicy.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiNavigationEvidenceInspector.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiNavigationFlowController.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiNicknameClickHitPolicy.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiPlatformIdentityParser.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiProfile.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiRowClickHitPolicy.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiTraversalCheckpointStore.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiTraversalState.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt`
- `app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapterComponents.kt`
- `app/src/main/java/com/freedom/app/AppCompositionRoot.kt`
- `app/src/main/java/com/freedom/application/ports/GestureCalibrationPresentationPort.kt`
- `app/src/main/java/com/freedom/application/ports/GestureSettingsRepository.kt`
- `app/src/main/java/com/freedom/data/MonitorStore.kt`
- `app/src/main/java/com/freedom/data/RunDiagnosticsManager.kt`
- `app/src/main/java/com/freedom/data/RunEventRollingStore.kt`
- `app/src/main/java/com/freedom/data/RunIncidentAiExport.kt`
- `app/src/main/java/com/freedom/data/RunIncidentEvidenceStore.kt`
- `app/src/main/java/com/freedom/data/ai/EncryptedAiModelConfigurationRepository.kt`
- `app/src/main/java/com/freedom/data/database/LocalConversationRepository.kt`
- `app/src/main/java/com/freedom/data/samples/SessionSampleArchiveIntegrity.kt`
- `app/src/main/java/com/freedom/data/samples/SessionSampleArchiveRecovery.kt`
- `app/src/main/java/com/freedom/ocr/OcrLifecycleStateMachine.kt`
- `app/src/main/java/com/freedom/ocr/OcrManager.kt`
- `app/src/main/java/com/freedom/ocr/OcrPluginHost.kt`
- `app/src/main/java/com/freedom/ocr/OcrPluginInstaller.kt`
- `app/src/main/java/com/freedom/ui/logs/SessionSampleArchiveManager.kt`
- `business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseInteractionEventClassifier.kt`
- `business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseInteractionEvidenceClassifier.kt`
- `business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseRuntime.kt`
- `business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseSessionState.kt`
- `business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseTask.kt`
- `business/src/main/kotlin/com/freedom/features/accountbrowse/DetailDwellScrollPolicy.kt`
- `business/src/main/kotlin/com/freedom/features/accountbrowse/ImageBrowsePlanningPolicy.kt`
- `business/src/main/kotlin/com/freedom/features/accountbrowse/ImagePagingProgress.kt`
- `business/src/main/kotlin/com/freedom/features/accountbrowse/ports/ImageIndexReadResult.kt`
- `business/src/main/kotlin/com/freedom/features/accountbrowse/ports/SocialBrowsePort.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/AiReplyPageObservationSemantics.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/AiReplyPageReadCoordinator.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/AiReplyTaskOwnership.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/ChatMessageReadCoordinator.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/PrivateMessagesTaskExecutor.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/PrivateMessagesTraversalTaskExecutor.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/ReceivedGreetingsTaskExecutor.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/ReceivedGreetingsTaskFlowController.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/ai/AiDecisionGateway.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/ai/AiModelCallDiagnostics.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/ai/AiModelConfiguration.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/ai/AiModelProvider.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/ai/AiReplyDecisionEngine.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/ai/AiReplyDecisionJsonParser.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/ai/AiReplyDraftCoordinator.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/ai/AiReplyPersonalization.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/ai/ReplySegmentTask.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/ai/ReplyTaskRepository.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/ai/VisibleDraftContext.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/domain/contact/ContactMessageLedgerRepository.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/domain/contact/TemporaryContactMessageLedger.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/domain/message/ChatMessage.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/domain/message/ChatMessageObservationIndex.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/domain/message/OcrContentToken.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/policy/ConversationFilterPolicy.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/ports/ChatDraftInputPort.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/ports/ChatPagePort.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/ports/ChatPageSnapshot.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/ports/ChatSessionManagementPolicy.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/ports/ChatSessionManagementPort.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/ports/MomoSayHiTraversalCheckpointRepository.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/ports/PrivateMessagesTraversalCheckpointRepository.kt`
- `business/src/main/kotlin/com/freedom/features/aireply/ports/ReceivedGreetingsSendReturnJournal.kt`
- `business/src/main/kotlin/com/freedom/features/conversation/domain/contact/ContactHistoryResolver.kt`
- `business/src/main/kotlin/com/freedom/features/conversation/domain/contact/ContactIdentity.kt`
- `business/src/main/kotlin/com/freedom/features/conversation/domain/message/ConversationMessageRecord.kt`
- `business/src/main/kotlin/com/freedom/features/gesture/GestureChoreographyRunner.kt`
- `business/src/main/kotlin/com/freedom/features/nearbybrowse/NearbyBrowseRuntime.kt`
- `business/src/main/kotlin/com/freedom/features/recovery/RecoveryCheckpoint.kt`
- `business/src/main/kotlin/com/freedom/features/recovery/RecoveryCheckpointVerificationCoordinator.kt`
- `business/src/main/kotlin/com/freedom/features/recovery/RecoveryContext.kt`
- `business/src/main/kotlin/com/freedom/features/recovery/RecoveryScheduler.kt`
- `business/src/main/kotlin/com/freedom/features/recovery/RecoveryTransactionState.kt`
- `business/src/main/kotlin/com/freedom/features/recovery/UnifiedRecoveryTransactionManager.kt`
- `core/src/main/kotlin/com/freedom/core/accessibility/api/AccessibilityGateway.kt`
- `core/src/main/kotlin/com/freedom/core/accessibility/api/NodeIdentityFingerprint.kt`
- `core/src/main/kotlin/com/freedom/core/accessibility/api/UnifiedAccessibilityEntry.kt`
- `core/src/main/kotlin/com/freedom/core/accessibility/diagnostics/NodeDumpFormatter.kt`
- `core/src/main/kotlin/com/freedom/core/accessibility/diagnostics/NodeSelectorDiagnosticsBuffer.kt`
- `core/src/main/kotlin/com/freedom/core/accessibility/events/AccessibilityEventEnvelope.kt`
- `core/src/main/kotlin/com/freedom/core/accessibility/events/InputOriginClassifier.kt`
- `core/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureDynamicsContracts.kt`
- `core/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureTimeDistributionPolicy.kt`
- `core/src/main/kotlin/com/freedom/core/accessibility/inspector/InspectorSearch.kt`
- `core/src/main/kotlin/com/freedom/core/accessibility/inspector/NodeInspectorOperations.kt`
- `core/src/main/kotlin/com/freedom/core/accessibility/overlay/FloatingButtonPlacement.kt`
- `core/src/main/kotlin/com/freedom/core/accessibility/query/AccessibilityCapabilityProfile.kt`
- `core/src/main/kotlin/com/freedom/core/accessibility/query/NodeLocatorCandidateBuilder.kt`
- `core/src/main/kotlin/com/freedom/core/accessibility/query/NodeSelectorExplainer.kt`
- `core/src/main/kotlin/com/freedom/core/accessibility/query/NodeTargetResolver.kt`
- `core/src/main/kotlin/com/freedom/core/accessibility/query/NodeTreeFilterIndex.kt`
- `core/src/main/kotlin/com/freedom/core/logging/NodeTreeCaptureBudgetPolicy.kt`
- `core/src/main/kotlin/com/freedom/core/logging/RunDiagnosticsModels.kt`
- `core/src/main/kotlin/com/freedom/core/logging/RunIncidentClassificationPolicy.kt`
- `core/src/main/kotlin/com/freedom/core/logging/RunIncidentEvidencePolicy.kt`
- `core/src/main/kotlin/com/freedom/core/runtime/PageFingerprintRouter.kt`
- `core/src/main/kotlin/com/freedom/core/runtime/TargetAppReadiness.kt`
- `gesture/gesture-android/src/main/kotlin/com/freedom/adapters/accessibility/android/GestureTrailOverlay.kt`
- `gesture/gesture-api/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureIntent.kt`
- `gesture/gesture-api/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureTypes.kt`
- `gesture/gesture-core/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureDynamicsPolicy.kt`
- `gesture/gesture-core/src/main/kotlin/com/freedom/core/accessibility/gesture/GestureGeometryPolicy.kt`
- `gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/GestureCommandCompiler.kt`
- `gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/GestureExecutionCoordinator.kt`
- `gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/GesturePolicyManager.kt`
- `gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/GestureRuntimeFactory.kt`
- `gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/GestureValidationTypes.kt`
- `ocr-plugin/src/main/java/com/freedom/ocr/plugin/model/OcrModelManager.kt`
- `ocr-plugin/src/main/java/com/freedom/ocr/plugin/runtime/OcrEngineHolder.kt`
- `ocr-plugin/src/main/java/com/freedom/ocr/plugin/runtime/OcrImageFdDecoder.kt`
- `ocr-plugin/src/main/java/com/paddle/ocr/engine/OcrInferenceDeadline.kt`

## 审核重点

1. 已完成项是否真的依据源码行为划分了观测职责、业务职责和共享能力。
2. 已完成项的源码行号是否能回溯到实际控制流。
3. 是否错误地把观测输出、页面事实、业务安全门禁或业务状态归入观测系统。
4. `R1_REWORKED_STATIC` 不得作为已完成项；`R1_NEEDS_MANUAL` 仍是未完成项。
