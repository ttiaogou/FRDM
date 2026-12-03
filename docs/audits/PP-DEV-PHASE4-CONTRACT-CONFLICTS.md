# PP-DEV 第四阶段：历史契约冲突清单

- 仓库/分支：`ttiaogou/FRDM` / `PP-DEV`
- 本次审计基线：`485070766321820675f87f63cd674c5ac1f6d385`；历史只读来源：`19ab9864023fe459537868f44668da3e59ae2f8e`
- 状态：历史登记24项 `CONTRACT_CONFLICT`；用户已明确主要业务裁决，详见文末2026-12-03裁决，独立子保护及等效验证仍未核销。没有删除测试、忽略失败、放宽断言或自行变更生产契约。
- 原14项的逐项源码、断言和映射细节见[原14项复核记录](PP-DEV-PHASE3-ORIGINAL-14-CONFLICT-REVIEW.md)。本清单把它们与第三阶段后续批次的12项新增冲突合并成统一索引。

## 每项冲突索引

公共依据：AGENTS.md“业务保护/冲突处理”，`docs/audits/BUSINESS-REGRESSION-PROTECTION-POLICY.md` 与第15分片“测试体系与工程验证”；模型重试、输入与持久化差异另参照第10/11/12分片，页面观察及滑动差异参照第2/4/6/13分片，截图状态差异参照第14分片。以下原始索引保留审计当时的待裁决建议；后续用户授权以文末裁决为准。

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

## 2026-12-03 用户裁决（现行执行依据，保护核销仍待验证）

以下按本清单 C01–C24 编号登记用户明确批准的业务契约。原14项的 C-13/C-14 对应本清单 C11/C12；本清单 C14 是模型恢复后的防重放保护，两者不得混淆。原审计索引保留作为历史证据，不代表本节之后仍全部待裁决。

| 适用项 | 用户裁决及后续保护要求 |
|---|---|
| C01 | 批准现行窄化例外：窗口、节点、坐标等严格前置条件完整时允许一次有界只读向上搜索，随后必须重新读取页面；其他读取失败和写权门禁保持原状。 |
| C02–C04、C06–C10、C13–C18 | 批准空输出路径最多两次模型请求（初次加一次重试）；第二次仍为空时生成本地保守回复，允许实际发送，但须走正常输入、发送、安全确认和计数流程。取消历史第三次 DeepSeek 纯文本兼容调用的要求；不得据此取消任务身份、单一终态、代次隔离、待执行重试取消、用户输入保护、严格安全解析、号码安全、发送确认、UNKNOWN 防重放或持久化恢复等独立保护。具体旧断言与现行路径逐项映射验证，未验证不得核销。 |
| C05 | 用户说明 DeepSeek 仅兼容现行源码中的格式，批准保留现行 DeepSeek 响应格式，不恢复历史兼容请求。用户随后明确批准 OpenAI 保留现行重试格式：初次 STRICT_JSON、第二次 SIMPLE_JSON；不恢复历史 OpenAI 每次重试严格 JSON Schema 的要求。仍须验证任务身份、输出契约及安全解析。 |
| C11–C12 | 批准同窗口反复明确未执行的档案滑动请求经有界退避后重新探测；仍须取得新鲜完整页面证据并通过原操作准入。未执行不消耗已完成滑动预算，新运行不得继承旧 hold，旧运行回调不得授权新运行。C11 档案页旧代回调隔离的直接等效覆盖仍须核实；原14项复核中的历史类为 MomoSayHiP4RegressionTest，本清单旧索引中的 VisibleDraftFlowTest 类名须以该历史来源复核，不能据误写核销。 |
| C19–C20 | 合法不回复决策与模型空输出、技术失败分离。第一次合法不回复允许再发起一次业务请求；第二次合法不回复进入本地保守回复并走正常安全发送链。业务二次请求不是技术重试，不因理由文字像技术错误而触发技术重试；保留合法无发送决策阶段不直接写草稿、不直接发送以及日志隐私保护。 |
| C21 | 无效协议允许再次请求，沿用现有退避层；无效原始内容不得形成草稿、泄露或直接启动发送。无效协议耗尽处置及与空输出/合法不回复混合结果的具体边界按现行源码核实，未获明确裁决不擅自改变。 |
| C22 | 保留现行 WAITING：SENT 收据持久化被拒时保留原始收据，等待持久化完成，期间禁止输入、发送和返回；不得推进下一条，不得因记账失败重复发送。恢复及跨运行收据保护另行验证。 |
| C23 | 保留现行真实证据契约：只有实际存在且匹配触发窗口的截图文件才可标记 CAPTURED；否则标记 MISSING 并保留来源引用，不伪造截图，不以此宣称采集覆盖已完成。 |
| C24 | 图片发送与消息拦截是两个独立子任务，各自按阈值触发。仅当两者有效阈值相同且启用时（例如 1/1），必须图片发送成功确认后才开启对应拦截；阈值不同按各自条件独立执行，不强制互相跟随。图片专项阈值已设置、默认拦截阈值为 0 时不得开启拦截。须覆盖独立触发、相同阈值顺序、图片未确认及默认拦截关闭等边界；不改生产默认值来适配旧测试。 |

登记状态：上述明确授权的契约进入待映射/待验证，不自动变更历史2651项分类或将 CONTRACT_CONFLICT 记为 EQUIVALENT_MERGED；C05 的 OpenAI 专属协议已明确批准；所有24项的主要业务裁决均已登记，但独立子保护和混合故障处置仍须核实。独立安全子保护和缺口不得因业务裁决被删除或放宽。此次仅记录裁决，不修改生产代码、测试、默认配置、CI 或断言，不核销 BGP-AUD-001。第五阶段参数化、重复断言及剩余场景审计继续保持未完成。

## 第五阶段 5.2 契约保护映射（基线 c3ad0724d46a93c8397c14ee47b53c32f42a620e）

基线 [CI #1445 / 47080960284](https://github.com/ttiaogou/FRDM/actions/runs/47080960284) PASS（架构、动作安全/业务闭环、两 APK；CodeQL/发布按条件跳过）。以下是按批准契约对现行源码和测试的映射，现有保护不因裁决而退役。B01 私聊含共享 AI、B02 招呼、B05 观测、B06 持久化等沿用第15分片职责；不以测试数或文件数为目标。新断言尚未执行，标记 PENDING；旧 CI 不是新断言的验证证据。历史主 TSV 未写回，仍不得提前改变2651项的分类。

| ID | 现行测试身份及保护 | 核验状态 |
|---|---|---|
| C01 | PrivateMessagesGoldenClosureTest#readFailureIsNotProofOfAbsentMessages；AiReplyObservationRuntimeTest#unreadCardOnlyDetailSearchesOnceBeforeIdentityOrOcrAndReobservesAfterCallback（一次提交、回调前不重读/不采集、回调后重读、不重复搜索）。 | 基线 PASS；历史映射已核对 |
| C02 | PrivateMessagesGoldenClosureTest#exhaustedModelRetryCannotConfirmBeforeFreshOutgoingEvidence：本地兜底先持久化、确认后唯一收据；拒绝准备不发送、释放门禁、FAILED_RETRYABLE，新增恢复后新鲜认领。 | PENDING |
| C03 | VisibleDraftFlowTest#deepSeekEmptyOutputRetryKeepsTheOriginalTaskIdentityAndStrictParsing 与 OpenAI 对应入口：新增两次尝试/一次重试/唯一 FAILED+EXHAUSTED 模型终态（未配置发送端的确定未发送场景）；模型终态不得与发送确认混同。 | PENDING |
| C04 | 同 C03；AiModelFailureDiagnosticsTest#realHttp200BlankThenNullThenValidJsonUsesFinalDeepSeekCompatibilityOnly：第三响应 canary 不被请求，无 6000ms 排程、无纯文本回退；保守结果按现行发送。 | PENDING（新增断言）；HTTP 基线 PASS |
| C05 | VisibleDraftFlowTest#openAiEmptyOutputRetryKeepsTheOriginalTaskIdentityAndStrictParsing：STRICT_JSON→SIMPLE_JSON，现进一步验证私聊与招呼。 | 原入口 CI #1445 PASS；扩展 PENDING |
| C06 | AiModelFailureDiagnosticsTest#realHttp200BlankThenNullThenValidJsonUsesFinalDeepSeekCompatibilityOnly：仅现行 JSON 解析/保守文本，不将 JSON envelope 作为消息；历史第三次非JSON兼容已明确替代。 | 基线 PASS |
| C07 | 同 C04；两次请求，第三纯文本及其 prompt 不再可达；HTTP 请求体仍为 json_object、无纯文本 prompt。 | 基线 PASS |
| C08 | VisibleDraftFlowTest 两 provider 恢复入口新增两 taskId 矩阵；每场景保持唯一 requestId、原 taskId、输出契约。 | PENDING |
| C09 | PrivateMessagesGoldenClosureTest#exhaustedModelRetryCannotConfirmBeforeFreshOutgoingEvidence：未确认无收据、实际保守发送成功后才持久化 SENT/唯一收据；VisibleDraftFlowTest#conservativeFallbackSendRejectionDoesNotCreateConfirmedReplyFact。 | 基线安全保护 PASS；C02 扩展 PENDING |
| C10 | VisibleDraftFlowTest#recoveredUnconfirmedOrUnknownSendNeverRewritesAfterRuntimeRecreation：空输出两次、本地兜底一次提交、UNKNOWN/未确认后重建无模型及重复发送。 | 基线 PASS |
| C11 | 历史身份纠正为 MomoSayHiP4RegressionTest#deferralDoesNotConsumeSwipeAndNewRunCannotInheritPreviousRetryHold。MomoIdentityProfileRecoveryTest#rejectedAndDeferredProfileScrollsShareRetryBudgetWithoutClaimingCompletion、MomoSayHiP4RegressionTest#staleRunCallbackAndResidualReadOnlyStageCannotAuthorizeNextRun、MomoSayHiProfileDeferredRetryGateTest#newContactGetsIndependentOpportunity。生产 MomoSocialAdapter 3590–3650 招呼回调由 run generation+rowKey+requestId 拦截；7080–7175 私聊由 pending 对象+requestId 拦截，公共 executeIdentityGesture 在 settle 前检查 isCurrent、单终态及 commandId，旧代不应改变 gate。 | 部件基线 PASS、源码映射成立；真实 adapter 档案 callback 故障注入及两调用者预算/重置组合验证仍 PENDING，不以独立 guard 测试冒充直接等效 |
| C12 | MomoIdentityProfileRecoveryTest#repeatedUnsubmittedSwipesRecoverOnTheSameWindowAfterBoundedWait：500/1000ms、重复回调不延长、30s 上限、窗口变化及 reset。 | 基线 PASS |
| C13 | VisibleDraftFlowTest#deepSeekEmptyOutputRetryKeepsTheOriginalTaskIdentityAndStrictParsing：任务身份、requestId、两协议及输出契约；新增两业务矩阵与终态。 | PENDING |
| C14 | 同 C10；保留 UNKNOWN 与 SENT_UNCONFIRMED 两个恢复分支。 | 基线 PASS |
| C15 | VisibleDraftFlowTest#modelLifecycleRuntimeResetCancelsPendingRetryOnce 及 #modelLifecycleComposerChangeCancelsWithoutAdditionalModelCall：取消唯一实际排队点、单一终态、无写入/额外请求。 | 基线 PASS |
| C16 | AiModelFailureDiagnosticsTest#realHttp200ThreeEmptyResponsesUseConservativeFallbackAndAwaitConfirmation：第三响应未消费，实际一次发送待确认、不得返回。 | 基线 PASS |
| C17 | AiModelFailureDiagnosticsTest#realHttp200BlankThenNullThenValidJsonUsesFinalDeepSeekCompatibilityOnly：blank/null 耗尽和任一空响应后有效 JSON 恢复分别验证，发送确认保持。旧名称仅作历史身份，不恢复第三调用。 | 基线 PASS |
| C18 | AiModelFailureDiagnosticsTest#reasoningOnlyThenStructuredPhoneDraftUsesConservativeFallback：reasoning-only→不安全号码拒绝、无输入/发送；reasoning-only→再次空响应允许兜底。 | 基线 PASS |
| C19 | VisibleDraftFlowTest#nonReplyDecisionLogsExplanationWithoutWritingOrLeakingPhoneNumber（隐私）；#validNoSendModelDecisionUsesConservativeReplyForBothBusinesses 新增两任务×WAIT/DO_NOT_REPLY 的第一次与第二次调用边界、未写入、无收据、分类及不额外调用。 | PENDING |
| C20 | VisibleDraftFlowTest#modelWaitWithTechnicalLookingReasonNeverSchedulesTechnicalRetry；C19 新断言要求 VALID_DECISION 和 VALID_NO_SEND_DECISION，不出现技术失败/空输出恢复日志。 | PENDING |
| C21 | VisibleDraftFlowTest#p3InvalidModelProtocolNeverLeaksDraftOrStartsSend：无效原始内容、两次分类、2500ms现行退避、同 requestId、无第三次、保守文本不含原始内容；#invalidModelOutputRemainsReclaimableWithoutAFalseSendGate。 | 同类耗尽基线 PASS；混合输出的边界待进一步核验，不擅改现行生产行为 |
| C22 | VisibleDraftFlowTest#rejectedSegmentPersistenceNeverAdvancesNextMessage：原 WAITING 禁止输入/发送/返回；新增两次拒绝同一完整 confirmationId，恢复时持久化原收据，后续新鲜读后才发送第二段，最终唯一消费收据。PrivateMessagesGoldenClosureTest#malformedFinalReceiptGroupCannotCompleteAndFreshReadbackResumesWithoutResend：最终组 readback 重试。 | PENDING；进程重建时未持久化收据恢复边界仍需独立核实 |
| C23 | D02RIncidentExportTest#exportsTrueProducerReferencesAndDecisionsWithNoExtraImageCopy（LAST_KNOWN 引用不冒充 trigger 文件，MISSING、OCR来源及真实决策保留）；RunDiagnosticsStabilityTest#sameWindowIncidentsCannotStealEachOthersTreeOrScreenshot。 | 基线 PASS，非全场景截图采集覆盖证明 |
| C24 | PrivateMessagesGoldenClosureTest#readsConfirmsCountsReturnsAndContinuesToNextPrivateUser 新增图片成功后默认拦截 NOT_DUE、NONE、不得确认拦截；ContactMessageLedgerTest 新增 #imageOnlyThresholdNeverEnablesInterceptionWhenDefaultIsDisabled、#differentEnabledThresholdsTriggerIndependentlyAtTheirOwnCounts，保留 #equalThresholdRequiresConfirmedImageBeforeInterceptionAcrossRestart、#zeroImageThresholdDoesNotCreateAnImageConfirmation、强化 #zeroThresholdsDisableActionsAndImageThresholdIsReportedOnce。独立阈值不意味着拦截已启用后可以绕过原联系人发送上限。 | PENDING；现行 runtime 实际接线及更广泛阈值变化仍需核对 |

本批不修改生产代码、算法、默认配置、CI、规范或既有断言预期；不删除任何测试/文件。已有 CI PASS 的行代表固定基线中所列现行测试存在并由全量入口验证，不代表历史主 TSV 已核销，也不代表真机验收。剩余直接 callback、混合输出、跨运行持久化恢复及阈值运行时接线不能提前宣称完成。第五阶段5.2保持 OPEN。

### 5.2 第二批剩余保护复核（基线 `811df4770f49a8e059fde593cc35991b89ebb47e`）

[CI #1451 / 47087219178](https://github.com/ttiaogou/FRDM/actions/runs/47087219178) 已成功，第一批新增断言与现有工程门禁通过。第二批只修改已有测试文件与证据映射，新增断言 PENDING；不改生产、配置、门禁规则或原有预期。

| ID | 第二批新增验证及源码事实 | 未结限制 |
|---|---|---|
| C11 | A05 `HistoricalAdapterA05BoundaryTest#test_profile_scroll_callbacks_preserve_both_transaction_owners_before_settlement` 检查真实调用者绑定、单终态、commandId、回调先校验后 settle、招呼 run reset 与私聊 pending reset；保留既有实际 gate/guard 组件测试。 | app JVM 仅 JUnit、无 Android/Robolectric 运行夹具，未直接执行 MomoSocialAdapter 的 Android 回调；不得冒充端到端故障注入。 |
| C21 | B01 `VisibleDraftFlowTest#mixedModelOutcomesKeepOneSharedRetryBudgetAndNeverAdmitInvalidPayload` 两业务覆盖空输出/无效协议双向组合及 WAIT/DO_NOT_REPLY 与两种技术结果的双向组合；一次退避、两次调用、唯一身份、分类及原始内容隔离。现行协调器 generateOnBackground 在技术失败→合法不回复时不进入 validNoSendRetryAttempt 分支，结束为合法无发送；合法不回复→空/无效则进入技术结果分支并本地兜底。两个技术无内容结果耗尽按现行兜底。 | 混合合法/技术终态存在方向差异，未获明确业务裁决，测试仅锁定安全与预算而非授权该终态；另发现非 retryable 技术失败及重试排程失败可直接进入本地保守策略（协调器 875–966），不能据此宣称所有兜底均发生在两次实际请求后。 |
| C22 | B01 `VisibleDraftFlowTest#rejectedReceiptWriteSurvivesCoordinatorRecreationWithoutResending` 模拟有/无显式 reset 的协调器重建，持久化拒绝后原发送证明仍在，两次新鲜同一气泡证据恢复同一可重算 confirmationId；拒绝期间 WAITING、无输入/发送/计数，恢复后唯一收据。 | 被拒的收据及 matchedKey 只在 pending 内存中，reset 清除；不是已经落盘的收据。进程死亡后若原气泡不可再确认，必须保持未知、不得重发；不能保证无原证据仍保留原 confirmationId。不改变持久化契约。 |
| C24 | B01 `AiReplyObservationRuntimeTest#imageOnlyFollowUpNeverStartsDisabledInterception`、`#imageDueBeforeInterceptionDoesNotTriggerLaterThresholdEarly`、`#interceptionDueBeforeImageDoesNotWaitForLaterImageThreshold` 复用真实 observation runtime 与 ledger；在受控平台端口上验证三种阈值组合、独立 child、收据与检查点。AppCompositionRoot 939–945 分别从 launch parameters 读取两阈值并接入同一 MomoSocialAdapter；runtime recordSuccessfulSend 4832–4841 分别传入账本，followUpEnabled 5575–5583 按 action 各自开关；runPrivateFollowUpObservation 持久化确认后才读取下一 pending action。相同 1/1 与图片未确认已有 runtime 测试，两者关闭已有 ledger 测试。 | 平台端口受控，不是真机；阈值动态变更时已有未决子任务的策略不在本裁决中，不擅改。 |

第二批提交后的验证仍待 CI。5.2 不提前关闭：C11 直接 Android 回调仍缺，C21 混合业务终态待裁决，C22 非持久化收据在缺少原气泡证据时不能声称完全恢复；历史主 TSV 不提前核销。C24 的运行时接线及受控端口验证已补齐，待本批 CI。

### 5.2 核销复核（固定证据 `70a27b277607d91ea286a7f6fda97c1c34e8be5e`）

[CI #1452 / 47089774399](https://github.com/ttiaogou/FRDM/actions/runs/47089774399) 完成 SUCCESS：架构、动作安全与业务闭环、Freedom/OCR debug APK 均 PASS；CodeQL 与发布按分支条件跳过，真机 NOT_RUN。上表历史 PENDING 是当时记录，现按此固定证据更新如下（仅核销历史契约迁移范围，不等于全业务真机验收或主 TSV 写回）。

| 核销状态 | 契约 | 依据及剩余边界 |
|---|---|---|
| CLOSED（21项） | C01–C10、C12–C20、C23–C24 | 第5.2首批与第二批表列测试映射及 CI #1451、#1452；保留所有既有独立安全断言。C23 只核销截图引用真实性原契约，不承诺全场景截图；C24 只核销已裁决固定阈值独立与同阈值顺序，不扩大到动态设置变更或真机验收。 |
| OPEN | C11 | gate/guard 组件与 A05 双调用者接线 PASS，真实 Android Adapter 旧回调故障注入仍无直接证据。 |
| OPEN | C21 | 混合20场景预算、分类、隐私 PASS；技术结果→合法不回复与反向组合的终态不同，非 retryable/排程失败单次兜底待独立裁决。 |
| OPEN | C22 | 当前运行 WAITING 原收据、同一气泡重建回归 PASS；未落盘收据在原证据丢失后不能保证恢复原 ID，持久化契约未变。 |

21项局部核销、3项保留 OPEN；BGP-AUD-001 仍 OPEN，历史2651项主 TSV 原分类不变，5.6 对账时按此固定证据进行持久化，不伪报历史台账已同步。依用户指示进入5.3 公共夹具及初始化收敛，以上3项继续追踪，不因切换施工而豁免。
