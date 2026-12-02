# PP-DEV 第四阶段：历史契约冲突清单

- 仓库/分支：`ttiaogou/FRDM` / `PP-DEV`
- 本次审计基线：`485070766321820675f87f63cd674c5ac1f6d385`；历史只读来源：`19ab9864023fe459537868f44668da3e59ae2f8e`
- 状态：24 项 `CONTRACT_CONFLICT`，全部等待裁决；登记不代表保护核销。没有删除测试、忽略失败、放宽断言或自行变更生产契约。
- 原14项的逐项源码、断言和映射细节见[原14项复核记录](PP-DEV-PHASE3-ORIGINAL-14-CONFLICT-REVIEW.md)。本清单把它们与第三阶段后续批次的12项新增冲突合并成统一索引。

## 每项冲突索引

公共依据：AGENTS.md“业务保护/冲突处理”，`docs/audits/BUSINESS-REGRESSION-PROTECTION-POLICY.md` 与第15分片“测试体系与工程验证”；模型重试、输入与持久化差异另参照第10/11/12分片，页面观察及滑动差异参照第2/4/6/13分片，截图状态差异参照第14分片。所有建议均为待裁决选项，不是已批准处置。

| ID | 历史用例身份 | 原测试要求 | PP-DEV 当前行为及生产代码依据 | 规范依据 | 建议处置 |
|---|---|---|---|---|---|
| C01 | `M01EPrivateDetailMessageSearchTest#readFailureIsNotProofOfAbsentMessages` | 未识别结构、读取失败、不可见或不完整都不能证明没有消息，也不得启动搜索。 | `PrivateDetailMessageSearchPolicy.kt` 在窗口、坐标、行数完整且无候选时允许对特定 `MESSAGE_ROWS_UNRECOGNIZED` 做一次有界只读上搜；其他读取失败仍拒绝。 | AGENTS 业务保护；第2/3分片页面与节点观察门禁。 | 裁决是否允许这一严格前置条件下的一次只读搜索例外；保持刷新后重读和所有写操作门禁。 |
| C02 | `VisibleDraftFlowTest#exhaustedEmptyOutputReleasesGateAndReclaimsPersistedModelTask` | 三次空输出调用耗尽后，显示保守草稿、释放门禁并留下可重新认领的失败任务。 | `AiReplyDraftCoordinator.kt` 的 `MAX_EMPTY_MODEL_RETRIES=1` 最多两次模型调用，后续进入本地保守回复；原三次条件不同。 | AGENTS 业务保护；第10/11分片模型恢复与重试生命周期。 | 裁决两次或三次上限及耗尽后的任务状态；不可仅因当前实现而核销旧断言。 |
| C03 | `VisibleDraftFlowTest#modelLifecycleEmptyRecoveryExhaustionHasThreeAttemptsAndOneTerminal` | 两次延迟重试（2500/6000ms），三次尝试后只产生一个 EXHAUSTED/FAILED 终态。 | 当前只安排一次重试，第二次调用后结束该空输出恢复路径。 | 同 C02。 | 裁决重试预算、延迟序列和终态语义；若批准现状，需保留单一终态/代次隔离保护。 |
| C04 | `VisibleDraftFlowTest#modelWaitAfterDeepSeekFallbackCannotStartAFourthRequest` | DeepSeek两次空输出后进行第三次纯文本回退调用，并禁止第四次调用。 | 当前最多两次调用，不再到达第三次纯文本请求。 | 同 C02；第12分片外部请求与输出契约。 | 裁决是否保留第三次兼容请求；不得将“没有第四次”误作完整等效。 |
| C05 | `VisibleDraftFlowTest#otherProvidersKeepStrictResponseModeOnEveryRetry` | OpenAI 每次重试继续使用 JSON Schema 严格响应模式。 | 当前重试协议设置为 SIMPLE_JSON；现有合并测试没有保留该 OpenAI 重试断言。 | 第10/12分片模型协议及外部输入校验。 | 裁决提供方重试格式；未裁决前保持冲突。 |
| C06 | `VisibleDraftFlowTest#plainTextResponseModeAcceptsNonJsonWithoutSendingJsonEnvelope` | 第三次纯文本模式可接受非 JSON 文本并形成草稿，不发送 JSON envelope。 | 当前重试上限使第三次纯文本分支不可达；第二次无可用内容转本地保守回复。 | 第10/12分片模型输出解析与输入安全。 | 裁决纯文本兼容路径是否仍属契约；未批准不得删掉历史身份。 |
| C07 | `VisibleDraftFlowTest#plainTextResponseModeIsUsedOnlyOnFinalDeepSeekRetry` | 前两次 JSON，最终第三次纯文本且 prompt 不再要求 JSON Schema。 | 当前第二次为 SIMPLE_JSON，第三次纯文本分支不可达。 | 同 C06。 | 分别裁决调用次数及最终输出协议。 |
| C08 | `VisibleDraftFlowTest#registryPreservesOriginalTaskAcrossEmptyModelOutputRecovery` | 私聊与招呼三次调用沿用原 taskId，协议顺序为严格 JSON、简单 JSON、纯文本。 | 现行测试证明两次调用期间 taskId 不变，第三次及纯文本阶段取消。 | 第10/11分片任务身份及恢复代次。 | taskId 子保护保留；单独裁决被移除的第三阶段，不将部分等效登记为整项已核销。 |
| C09 | `VisibleDraftFlowTest#repeatedEmptyOutputStopsAfterTwoScheduledRetriesWithoutSending` | 两次排队重试后不发送、释放发送返回门禁。 | 当前一次重试后可进入本地保守回复的输入/发送链。 | 第9/10/11分片发送前检查、恢复与租约。 | 裁决空输出后的发送路径；无论结论如何均保留发送确认、唯一收据与幂等门禁。 |
| C10 | `VisibleDraftFlowTest#uncertainSendAfterDeepSeekFallbackStaysUnknownWithoutRegeneration` | 第三次模型回退生成草稿；发送不确定后进入 UNKNOWN，禁止重生成或重复发送。 | UNKNOWN 防重放保护仍有现行覆盖，但第三次模型生成已被本地保守回复替代。 | 第10/11/12分片发送状态、重试及输出安全。 | 保留 UNKNOWN/不重放；裁决生成路径是否变更可接受。 |
| C11 | `VisibleDraftFlowTest#deferralDoesNotConsumeSwipeAndNewRunCannotInheritPreviousRetryHold` | DEFERRED 不消耗已完成滑动预算；新运行不得继承旧 hold；旧代回调不可授权新运行；同窗口第二次延期保持阻塞。 | 现行身份恢复测试覆盖 DEFERRED/预算/gate reset；档案页 gate 采用同窗口有界退避后可重试，未找到原“旧代档案回调隔离”断言的直接映射。 | 第2/4/6/11/13分片操作权、手势执行、代次和恢复。 | 分开裁决同窗口解锁期限及旧代回调子保护；保留已确认的预算与新运行隔离检查。 |
| C12 | `MomoSayHiProfileDeferredRetryGateTest#secondDeferralSuspendsRepeatedRequestsUntilWindowEvidenceChanges` | 同窗口两次不同请求延期后，即使等待较久也持续阻止请求，直至窗口代次或 Activity 证据变化。 | `MomoSayHiProfileDeferredRetryGate.kt` 按失败次数有界退避；现行测试允许同窗口等待后再探测。 | 第2/4/6/13分片页面证据、操作权及手势恢复。 | 裁决永久等窗口变化还是有界退避；不得悄然改生产门限或删除历史要求。 |
| C13 | `VisibleDraftFlowTest#deepSeekEmptyOutputRetryKeepsTheOriginalTaskIdentityAndStrictParsing` | 历史恢复序列覆盖初次及后续两次重试，维持原任务身份与严格解析，并继续第三次协议阶段。 | 当前最多一次重试、两次调用；第一轮审计记录的 2500/6000ms、STRICT_JSON/SIMPLE_JSON/PLAIN_TEXT 全序列不可达。 | 第10/11分片模型重试与任务身份。 | 裁决三次还是两次尝试；原任务身份、请求关联和严格安全解析始终保留。 |
| C14 | `VisibleDraftFlowTest#recoveredUnconfirmedOrUnknownSendNeverRewritesAfterRuntimeRecreation` | 在未确认/UNKNOWN 及 runtime 重建后不重写、不重复请求或发送；覆盖旧三阶段恢复序列。 | 防重复写入的安全断言保留，但第三阶段不再发生；现行仅两次调用。 | 第10/11分片生命周期、UNKNOWN 与幂等。 | 保留不重放断言；仅对三阶段调用差异作裁决。 |
| C15 | `VisibleDraftFlowTest#modelLifecycleRuntimeResetCancelsPendingRetryOnce` | 重置 runtime 时取消尚未执行的重试，且只产生一次终态；旧序列可有两个排队间隔。 | 当前只存在一个重试排队点；更深的待执行重试不可达。 | 第11分片异步生命周期与代次隔离。 | 保留现行可达取消检查；裁决第二个历史重试点的保护是否被正式替代。 |
| C16 | `AiModelFailureDiagnosticsTest#realHttp200ThreeEmptyResponsesUseConservativeFallbackAndAwaitConfirmation` | 三次真实 HTTP 200 空响应后使用保守结果并等待确认。 | 当前协调器最多两次模型调用，第三个响应探针不会被请求。 | 第10/12分片模型响应和确认门禁。 | 裁决请求次数；确认/发送安全断言不得放宽。 |
| C17 | `AiModelFailureDiagnosticsTest#realHttp200BlankThenNullThenValidJsonUsesFinalDeepSeekCompatibilityOnly` | 空白、null 后的第三次兼容请求可以返回有效 JSON，按兼容解析输出。 | 当前第三次 DeepSeek 兼容模式不存在；现行测试仅走两次模型调用。 | 第10/12分片协议降级及解析。 | 裁决第三次兼容层是否需要恢复；在确认前冲突保留。 |
| C18 | `AiModelFailureDiagnosticsTest#reasoningOnlyThenStructuredPhoneDraftUsesConservativeFallback` | reasoning-only 结果后，后续结构化响应仍按原恢复序列检查，并对不安全号码采用保守处置。 | 当前两次调用上限改变后续结构响应的可达性；不安全号码保守断言仍须保持。 | 第9/10/12分片输出校验、个人信息与发送安全。 | 只裁决后续请求可达性；保留号码安全与确认断言。 |
| C19 | `VisibleDraftFlowTest#nonReplyDecisionLogsExplanationWithoutWritingOrLeakingPhoneNumber` | 有效 WAIT/不回复决策只调用一次模型，不写入草稿且日志不泄露号码或原始理由。 | 当前对无可用内容/有效无发送决策会再提交一次模型；CI 曾观察调用数及匹配事件增加。依据 `AiReplyDraftCoordinator.kt` 第876–979、1035–1067行（审计基线）。 | 第10/12分片职责隔离、输出隐私；第15分片禁止放宽有效断言。 | 裁决是否批准第二次业务提交；日志脱敏、不写入和不发送断言必须保留。 |
| C20 | `VisibleDraftFlowTest#modelWaitWithTechnicalLookingReasonNeverSchedulesTechnicalRetry` | 合法 WAIT 不因理由文本像技术错误而触发技术重试/第二次提交。 | 现行协调器对无发送决策的路径会再次提交；“技术性文本不可重试”边界须与业务二次请求分开。 | 第10/11/12分片决策分类、技术重试及隐私。 | 明确合法 WAIT 与技术失败的调用次数契约；不得把二者合并成放宽断言。 |
| C21 | `VisibleDraftFlowTest#p3InvalidModelProtocolNeverLeaksDraftOrStartsSend` | 无效协议不产生草稿、不泄露无效内容、不启动发送，历史断言为一次模型请求。 | 现行可在无可用内容时再次提交；CI 观察到调用两次。 | 第9/10/12分片解析、草稿和发送安全。 | 裁决二次提交边界；无草稿、不泄露、不发送的安全条件无条件保留。 |
| C22 | `VisibleDraftFlowTest#rejectedSegmentPersistenceNeverAdvancesNextMessage` | SENT 持久化被拒时进入 UNKNOWN，不推进下一条。 | 现行保留同一收据并处于 WAITING，阻止输入、发送、返回直到持久化确认；CI 未证明后续安全退化。 | 第10/12/15分片持久化与失败边界。 | 裁决 UNKNOWN 与 WAITING 的恢复契约；“不推进下一条”保持断言。 |
| C23 | `D02RIncidentExportTest#exportsTrueProducerReferencesAndDecisionsWithNoExtraImageCopy` | 来源回调确实引用截图时可标为 SOURCE_CALLBACK_REFERENCED，且不复制图片。 | `RunIncidentAiExport` 仅当现场截图文件与触发窗口匹配时标记 CAPTURED；否则 MISSING，但保留引用，不伪造文件。 | 第14分片现场证据必须真实关联、缺失状态显式表达。 | 裁决历史“引用即可算来源截图”是否被真实文件匹配契约替代；禁止生成虚假截图。 |
| C24 | `PrivateMessagesGoldenClosureTest#readsConfirmsCountsReturnsAndContinuesToNextPrivateUser` | 历史夹具仅设置 imageThreshold，预期确认图片后触发拦截并继续闭环。 | 当前 `defaultInterceptionThreshold=0` 时图片不形成待处理拦截；显式阈值1,1的 `LedgerCommitFixture` 分支仍覆盖启用行为。 | AGENTS 默认配置保护；第10/15分片回归及契约冲突规则。 | 裁决历史前置条件是否仍要求拦截；不得改生产默认值或移除历史场景。 |

## 失败归类与本轮处置

| 失败类型 | 证据及结论 |
|---|---|
| 导入、类/方法、夹具/API 适配 | 早期失败经测试侧导入、现行接口和等效夹具适配；历史身份及有效断言保留，后续完整 CI 通过。 |
| 架构检测边界 | CI #1376 的唯一提取边界失败通过调整现有检测器的源码边界定位修复；原检查及保护谓词保留，CI #1377/#1379 通过。 |
| 生产行为退化 | 两项原始模型理由/详情日志隐私缺陷已修复并由后续测试及 CI 验证，见生产缺陷清单。当前 CI #1388 未显示新增生产回归。 |
| 新旧契约冲突 | 上述24项逐条登记，均未擅自裁决；冲突清单不等同保护核销。 |
| 退役 | 无正式废弃证据，无退役候选，见退役清单。 |

CI #1388 / run `46976383724` 针对 PP-DEV HEAD `485070766321820675f87f63cd674c5ac1f6d385` 由 push 触发并成功：架构边界、动作安全与业务闭环、Freedom debug APK、OCR 插件 debug APK 均 PASS；CodeQL 和发布任务因工作流条件 SKIPPED。真机验收不由 CI 替代，仍为独立事项。此前失败及逐次修复记录保留在 AUDIT_CHECKPOINT.md。

## 冲突处置边界

用户表示裁决稍后进行。本报告只准备可审阅的证据与建议，不要求本轮裁决。裁决前保留相关测试和原断言；不得修改生产配置/算法/契约，不得增加忽略标记或退役身份。