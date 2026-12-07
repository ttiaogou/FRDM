# BIR-01-R2-07B-02｜路由恢复与样本归档接线补充

状态 PARTIAL / NOT_FOR_IMPLEMENTATION。源码基线 a34c73657161e98d3e20523779fbc3136dec85a6；Runtime blob e53c6f4bb40fa7a78a7b6a7b8f09ec2809d40666。提交前发现并行 9e5a1e4bfb761fd280341e2e0902c7ffbb1a5c7f 新增 BRANCH-CUTOVER、BRANCH-CAPTURE、PORT-CONSUMERS、INTEGRATION-REFERENCES 及主台账；对比无生产改动。遵从其 B01–B17，不新增重复目标方法。本续页补其第5节未完成的 route/recovery/lifecycle 与样本锁；不覆盖并行私聊材料。不授权实际生产迁移。

## 1. 路由证据与恢复接线
源 B=business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt；G=既有招呼 flow/专属 recovery adapter，I=既有配对调度及组合，S=既有共享观察恢复权威。不得创建第二 reducer、lease、page-read 或操作入口。07B-1 已读的 1364–1548、1948–2057 沿用其合同，不重复切线。

### B:2199–2418
G 负责原专属页面证据计算，输入本次 observation、inspection、previous、matchedRouteId、activeTaskId 与共享上下文只读事实；输出原 entryCardEvidence、verifiedEntryCardTransition、receivedGreetingsEntryCardTransition、receivedGreetingsIdentityProfileTransition、receivedGreetingsChatDetailTransition、activeReceivedGreetingsChatDetail、greetingDetailIdentityRecheckTransition、unverifiedGreetingDetailReturnTransition、receivedGreetingsWorkflowTransition、pendingGreetingDetailReturn、verifiedEntrySource。不得合并为一个通用授权布尔值。
- entry card 仅 matchedRouteId==null 时读取；currentEntryCardEvidence 仅 ownedNavigation 或同任务/route/run recovery；异常/null/blank 无证据。旧 list→NON_CHAT 仅流程提示，不是 confirmed card；blank Activity pending 仍进入原 bounded evidence check。
- identity profile 须 active task/run/lease、无 recovery/return、目标包、NON_CHAT、NAVIGATING 和原 port active 证据；未确认且 route=null 的 pending profile 保持原 holdOwnedIdentityNavigationObservation 并截断，不生成 list checkpoint。
- detail admission 须独立确认页、目标包、当前招呼 lease、前序 NON_CHAT 或同会话 offscreen 未绑定 detail 或原 identity recheck verified，再加 inspectGreetingChatAdmission(requireDetailReady=true)。已绑定 detail 用 greetingBoundReadPreparationRejectReason。未绑定身份 recheck/隔离额外排除 send/draft/control recovery，且 identity recheck 优先，不获得 OCR 权。
- 已确认 profile 且页面变化时，只有 pendingNavigationSourceResult.targetActivityClass 匹配才消费 ticket；共享 ticket 仍由 S 持有，G 请求消费而非另存。detail return 缺 generic ticket 时，原 unmatched return + task lease + list route/package/page + 原 detail-return active(source)，无 recovery/send/draft/completion return，才继续原 double-sample return。
- pending navigation hold 仅 no route 或共享 detail route；同包 previous + identity changed + 原 pending gate 通过时 S 净化原比较源并 return；不压制其他 route。entry source UNKNOWN 同 Activity 原只读 GREETING_ENTRY_ROUTE_RETRY 并 return；verifiedEntrySource 只在确认 CHAT_LIST 与 messageList route 时成立。
- S 保留 shouldCreateRouteRecovery 与 privateIdentityReturnTransition、privateSendReturnedToInbox、interruptedPrivateVisitReturned；原全部否决条件（包括 verifiedEntrySource、workflowTransition、verifiedGreetingsInboxReturn、pendingGreetingDetailReturn）仍在原位置计算。I/G return hold 不能替代全局 route 裁决。

### B:2418–3014
- 2418–2494：completion return hold 优先于普通 recovery；private detail route 变更、tryVerifiedPrivateRecoveryToGreetingsHandoff 留 I。list recovery→detail 的 greetingReturn 必须原招呼 checkpoint、非 completion return、原详情独立身份确认。greeting detail→list 仅已有 greeting recovery、原 detail route、匹配 list route；保持 invalidateFingerprint、原持久发送事实条件及 Android READY，再 rebindInterruptedVisitRoute 并 return。不能重新生成 checkpoint 身份。
- 2497–2544：S 保留 recovery 编排；G 提供原详情/列表校验和 checkpoint 事实。greetingDetailRecovery 与 sharedGreetingsRecovery 不同；recoveringEntryCard 仅既有 checkpoint 且独立 card 证据可替代未匹配 route。原详情 route/visit 不匹配或 list checkpoint 不匹配（含代次）invalidateFingerprint、原 verifier reject 与只读重检，不进入通用 resume。
- 2607–2705：共享样本 identity 原 S；G verifier.observe 保留 checkpointId/recoveryReason/restoreSource/routeVerified/executionStatus 与实际 observationGeneration；拒绝不 fallback 到 generic 两样本。
- 2715–2781：greeting detail targetTaskId 必须原 G；shared greeting proof 且非 card 先 synchronizeRecoveryConfirmation 与 fresh fingerprint；失败 deferResume；原租约、generation、fingerprint 门保持；仅 completeResume 成功才 acknowledgeVerifiedCheckpoint，再 clearGreetingResumeProof/retryAttempt=0/reset route。
- 2826–2891：详情恢复必须 isVerifiedRecoveredGreetingDetail 且 rebindRecoveredGreetingVisit(draftVisitToken)，否则原 invalidate+重检。markUiOwnershipTransferred、取 completedRecoveryEvidence、保留 source/verified 事实、清原 greeting visit 次序保持；原成功条件才 clear recovery。detail recovery 清 G checkpoint/verifier 后 markStarted；shared list 清对应 checkpoint，不影响私聊 durable journal。
- 2924–3014：detail 恢复只恢复原 visit，draft pending 时原 retry；list 原 clearGreetingResumeProof/reset、markStarted/synchronizeRecoveryConfirmation 及后续任务消费保持。3014 后续还需连续核验，本段不宣称覆盖整个恢复函数。

## 2. 读取批次的附加切线（避免重复 B11–B14）
- 6847/6873–6897：诊断 task id 原 active task；ownsTask 失败先拒绝；按 B11 原 binding/window 检查、发布所属 baseline。
- 6908–6936：historical send obligation 优先于普通 draft/search/return；单次 fresh snapshot，G 原 ownsTask+binding check，P 原 verified detail；失败只读 proof retry。recoveredVisit 仅 P；原 resolveBoundSendRead、matcher 结果与历史后续保持。
- 6946–6978：G 已确认 send 则 completeConfirmedGreetingSend 后 return；非 recovered private/observed detail 的普通 send proof 中 G 重新 read fresh，null 按 obligation 选 proof/OCR retry，resolveBoundSendRead=null 截断。callback 后重新计算 greetingDetail，不沿用旧业务判定。
- 7264–7345：沿用 B12 唯一 OCR flight；原 limit=10、捕获 ocrSnapshot/ocrVisit/ocrGreetingBinding.takeIf(greetingDetail)/ocrRun 与 forceScheduledDelivery 条件。保留 private callback 的 revalidate 路径，G 的 fresh/binding/same window/batch proof、busy 拒绝和原 snapshot 递归进入同一 handler。不得用新 binding 替换捕获值。
- 7383–7460：unresolved suffix 进入原 structural recheck，shared visual failure evidence 与两次快速重试不变；G 不可读或未准入只保留原 visit 并原 scheduleReceivedGreetingsRecoveryRetry；P 原 private retry。
- 7470–7486：G rowIdentity 仅 currentContactIdentity，直接采用，不走 display-name/contact history；P 原 observed/fallback 路径保持。
- 7531–7560、7586–7635：沿用 B13/B14 同一方法设计和原 lease/marker 校验。no-send 不产生 quota 或 receipt；sample 不作成功；原 accepted/no hold/no pending 才 retry。未覆盖 7050–7263、7400–7449、7500–7530 的全部间接依赖，不能据此宣称完整闭包。

## 3. 生命周期与事件
- B:3973–4095 reset 保留单次 sampleStartGeneration/sessionActionGeneration 失效、onDraftRuntimeReset、原取消先于状态清理；G 清 checkpoint/verifier/probe/flow，I 清 cross-task/paired；共同 read/observation/recovery 不复制。4083–4087 quiet task cancel→null→generation++→清 user flags 归共同 owner（07B-1 纠正）。保留 durable private ledger 与 preservePendingRecovery。
- B:4877–5006 requestUnifiedPauseAndCheckpoint：S 保留 admission/identity/cancel/pause；G recoverGreetingDetail=task==G && active && 非 completion return && binding.runGeneration==current。共享 detail route 只是执行 route，必须仍由 receivedGreetingsRecoveryRoute.saveCheckpoint 保存原记录；reset verifier→load G repository→PAGE_OBSERVATION restoreSource→原 savedAtEpochMs/identity。invalidatePendingMessageRead(retainGreetingVisit=recoverGreetingDetail) 先于取消老命令，非 completion return 才 suspendForRecovery；原 PAUSED 与调度不提前。
- B:5216–5270 requestPageRouteObservation：private followup 优先；无 recovery 时原 G/P model-failure lane 唤醒；protected inspection 先 return；仅 recoveredTaskId=G 且原 lease/active、无 recovery/return/user/draft/send/control、专属 entry pending、已有 explicit inspection 且 purpose=GREETING_ENTRY_ROUTE_RETRY 才清 G retryAttempt 并立即新观察。不是新操作权。
- B:5282–5534 startup：共同 sample-start gate/generation 与 scheduler failure 封存保持；G reconnect reload 在 durable record 检查前，只有 selected G 且 run started 才 load/恢复；同 checkpoint identity 与 SERVICE_RECONNECT。I 保留 supportsReceivedGreetingsStartup=selectedG || supportsWorkflow，支持时先 probe 不先 claim private；各业务 reset；greeting-first load 私聊记忆但不激活 competing lease；pending recovery 关可选 G probe；原 private startup verify 保持。无 sample archive 不自主点击。
- B:5535–5652 event：单一 event/debounce/region pipeline；I/G 仅 run、非 active、supportsWorkflow、PAGE_CHANGE_RECHECK_EVENT_TYPES 时设 probe/onPageChangeEvent。windowTransition 清 pair wake/return samples，pending recovery 分路 defer verifier；windowTransition/chatListNavigation 先 invalidatePendingMessageRead 再 debounce；protected send/private inspection 不被替换；probe pending 原 purpose RECEIVED_GREETINGS。不另建 listener。

## 4. 样本归档精确接线（07A 及 B15–17 补充）
A=app/src/main/java/com/freedom/adapters/social/momo/。实读 MomoChatSampleMetadataStore.kt blob 9ab0abf8af2b41640c81acde306306f3c7218727、MomoChatSessionSampleStore.kt blob 42febf258e443f9c70d30b825e0a781c7480ee04、MomoChatSampleDataMapper.kt blob 44b49beda869400e9510e07b40eae4ea7a359349。
1. MetadataStore :18–29、82–146 迁入 A/receivedgreetings/sample/MomoReceivedGreetingsSampleRecorder.kt；header diagnostic :31–80 保留共享。DataMapper :69–134 的 sayHiInspectionJson 随 recorder（或同目录专属 mapper）；公共 evidenceJson/rectJson 复用唯一实现。原 JSON 字段及插入顺序不变（signature 对字节敏感）。
2. SampleStore :544–558 两个 @Synchronized wrapper 的锁是原 SampleStore monitor，而非 recorder lock。由现有 SampleStore 提供中性同步 run-scoped extension 接入；原 composition 注册同一 recorder 实例。所有读取 isRunAcceptingRecords/runDirectory、signature/count 和文件写入在原 monitor 串行；原 lazy NONE 初始化保持串行。不得新增第二 run、线程、独立锁、ZIP 入口或暴露无锁 recorder。旧 wrapper 切流后退役。
3. beginRun :125–170 成功封存旧 run、owner marker、建目录、generation++ 后、sessionListStore.resetForNewRun 前（:159）调用 recorder.resetForNewRun；清 count/signatures。旧 seal 失败不得 reset。finishRun :638 起同 monitor 读取 summary，保持 runFinishedAtMillis、run.jsonl、packageVerifiedArchive、源目录删除与 owner marker 顺序。未来退役无注册时共享历史 schema 投影 count=0/textIncluded=false/localOnly=true/textFile=NULL，旧封存归档不重写；正式迁移必须注册。
4. identity :82 起保留 run accepting/非空 rowKeyHash/目录门、全部字段；sayhi_identities.jsonl 原 append+fd.sync、异常 false，不增加原不存在的截断回滚或 failure count。inspection :109 起保留 UNKNOWN 拒绝、100上限、SHA-256 JSON UTF-8 signature、去重、sampleIndex=count+1、sayhi_pages.jsonl append+fd.sync；仅成功才加 signature/count，失败截断原长度、原 onArchiveWriteFailure、false。保留 local-only 文本合同。
5. SampleStore :721/:776 sayHiPageSampleCount；:737–739 privacy 三字段和文件名；:832 sayHiSamples 诊断数值保持。真实 producer Adapter :4077/4094/6194 一起改接；旧 metadata 专属状态、wrapper、mapper 专属实现退役。共享 chat sample/history/node-tree/log/archivePort 保持。
6. 已确定锁、生命周期与写入合同；唯一组合构造位置、全部消费者/fixture、历史归档读取消费者仍需核对，不宣称删除实验通过。

## 5. 工程规则索引的实际分组
已读 07 ENGINEERING-REFERENCES 规则名与路径索引，不是规则本体的完整复审。下一批按实际断言逐条替换目标：
test_ai_boundaries.py 的 gateway/registry/history/策略隔离；test_entry_authorization.py 的 l10b card/two sample owner/l10c quota/greeting window sync/filter；test_gesture_safety.py 的 canonical GestureApi 扫描需覆盖移后 workflow/shared navigation；test_lifecycle_recovery.py 与 verify_boundaries.py 的 route/checkpoint/paired/OCR/旧代次及顺序；test_responsibility_ownership.py 的 platform_ownership_violations、greeting_transient_state_violations、evidence_ownership_violations、model_failure_retry_lifecycle_violations、task_state_encapsulation_violations 及其反向注入；test_page_observation.py 的 profile ID before scroll/窗口/settlement；test_observability.py 的 sample start gate/node queue；test_engineering_delivery.py、verify_business_results.py、business_capability_evidence.json 的三黄金闭环真实独立执行。保留每个正向、负向及缺失/重复 owner 检查，不以通配或减少扫描取代。尚非精确规则替换清单。

## 6. 状态
本轮新增已读路由/恢复、批次附加分支、生命周期及样本锁裁决；吸收并行 07B BRANCH-CUTOVER 的接线，不另造同义方法。仍缺完整间接闭包、adapter 剩余混合依赖、全仓生产/测试反向引用、精确工程规则替换、两业务包路径/配对归属冲突及最终退役总表。容器无 checkout 且 git ls-remote DNS 失败，仅能逐文件核对，未执行编译/CI/真机/删除实验。R2-07 继续 OPEN；不转交 Codex 自行推理。
