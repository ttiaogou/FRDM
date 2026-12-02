# PP-DEV 第三阶段原14项候选逐项复核

## 审计边界与结论

- 仓库 ttiaogou/FRDM；唯一写入分支 PP-DEV。
- 审计提交前 HEAD：a8e19a5ee176c3b04f807359157879bd33a763f7。旧用例固定只读来源：19ab9864023fe459537868f44668da3e59ae2f8e。
- 结果：12项 CONTRACT_CONFLICT 待用户裁决，2项 EQUIVALENT_MERGED。冲突登记不等于历史保护核销完成。
- 依据：旧测试原文、PP-DEV现行生产代码和合并测试，以及现行 AGENTS.md、业务回归保护规范、15测试工程规范。规范要求保留失败边界，记录新旧行为及依据；未经授权不得改生产行为、删除或放宽断言。
- 本轮仅对源码与断言做只读对照并更新审计记录；不改生产代码、测试、CI、门禁或默认配置；未运行测试或CI。

## 逐项结果

| # | 历史用例 | 历史保护 | PP-DEV现状及复核结论 |
|---|---|---|---|
| 1 | M01EPrivateDetailMessageSearchTest.readFailureIsNotProofOfAbsentMessages | UNRECOGNIZED_STRUCTURE 与不完整、不可见、过期、截断及读取失败一样，不得推断“没有可见消息”。 | PrivateDetailMessageSearchPolicy 当前在窗口/坐标/行数完整、无 OCR/消息候选且状态为 MESSAGE_ROWS_UNRECOGNIZED 时，明确允许 UNKNOWN + UNRECOGNIZED_STRUCTURE 触发一次有界只读向上搜索；其他失败保护仍拒绝。CONTRACT_CONFLICT：是否允许此类结构未知行启动搜索需裁决。建议明确裁决是否批准这项带严格前置条件的窄化例外；不批准则生产条件需另行授权调整。 |
| 2 | VisibleDraftFlowTest.exhaustedEmptyOutputReleasesGateAndReclaimsPersistedModelTask | 三次模型调用耗尽后显示保守草稿、释放门禁并将持久化任务保留为可重试失败。 | 现行 MAX_EMPTY_MODEL_RETRIES=1，最多两次调用后进入本地保守回复。新测试 deepSeekEmptyOutputRetryKeepsTheOriginalTaskIdentityAndStrictParsing 覆盖两次调用和同一任务身份，没有复现第三次调用路径。CONTRACT_CONFLICT：调用上限与耗尽处置前提不同。 |
| 3 | VisibleDraftFlowTest.modelLifecycleEmptyRecoveryExhaustionHasThreeAttemptsAndOneTerminal | 两次延迟重试（2500ms、6000ms），三次尝试后只发一个 EXHAUSTED/FAILED 终态。 | 现行上限为一次重试；modelLifecycleRuntimeResetCancelsPendingRetryOnce及恢复成功用例只核验一次排队重试。CONTRACT_CONFLICT：重试次数、延迟序列及终态从三次尝试改为两次尝试。 |
| 4 | VisibleDraftFlowTest.modelWaitAfterDeepSeekFallbackCannotStartAFourthRequest | DeepSeek两次空输出后进行第三次纯文本回退调用；不得出现第四次调用。 | 现行只执行一次重试，第二次空输出直接本地保守回复；没有旧的第三次纯文本调用。CONTRACT_CONFLICT：虽仍不发生第四次调用，历史第三次兼容回退调用已被移除。 |
| 5 | VisibleDraftFlowTest.otherProvidersKeepStrictResponseModeOnEveryRetry | OpenAI每次重试均使用 JSON Schema 严格响应格式。 | 当前协调器第1次重试设为 SIMPLE_JSON；现有合并测试没有 OpenAI 重试的对应断言。CONTRACT_CONFLICT：提供方重试协议发生变化，需裁决旧严格模式是否仍为契约。 |
| 6 | VisibleDraftFlowTest.plainTextResponseModeAcceptsNonJsonWithoutSendingJsonEnvelope | 两次空输出后以纯文本模式请求第三次；接受非 JSON 文本并将其写为草稿。 | 现行最多两次调用，不再发第三次文本响应；第二次无可用内容转本地保守回复。CONTRACT_CONFLICT：接受非 JSON 模型输出的路径消失。 |
| 7 | VisibleDraftFlowTest.plainTextResponseModeIsUsedOnlyOnFinalDeepSeekRetry | 前两次使用 JSON Schema；最终第三次用纯文本，且提示词移除 JSON Schema 要求。 | 当前 DeepSeek第二次调用为 SIMPLE_JSON；retry cap 令第三次纯文本分支不可达。CONTRACT_CONFLICT：最终协议与调用次数均不同。 |
| 8 | VisibleDraftFlowTest.registryPreservesOriginalTaskAcrossEmptyModelOutputRecovery | 私聊及招呼在三次调用中保留原始 taskId，并依次使用严格 JSON、简单 JSON、纯文本。 | 当前合并测试确认招呼 taskId 在两次调用内不变，模式为严格 JSON、简单 JSON；taskId 不变子契约仍受保护。CONTRACT_CONFLICT：第三次尝试及纯文本协议取消，不是 taskId 断言丢失。 |
| 9 | VisibleDraftFlowTest.repeatedEmptyOutputStopsAfterTwoScheduledRetriesWithoutSending | 三次调用、两次已排队重试；最终不提交发送，并释放发送返回门禁。 | 当前一次重试后本地保守回复可继续执行输入/发送流程；现行 emptyFailuresRemaining=3 场景只发生两次模型调用。CONTRACT_CONFLICT：重试预算和空输出后的处置流程都变了。 |
| 10 | VisibleDraftFlowTest.uncertainSendAfterDeepSeekFallbackStaysUnknownWithoutRegeneration | 两次空输出后第三次模型调用产出草稿；不确定发送时任务进入 UNKNOWN，禁止重生成/重复发送。 | 当前回归仍检查保守回复发送后的 UNKNOWN 与禁止重复发送，但两次空输出后走本地保守回复，并无第三次模型生成。CONTRACT_CONFLICT：未知发送防重放子保护保留，待发送内容的模型恢复契约改变。 |
| 11 | VisibleDraftFlowTest.runtimeResetAfterFirstRetryCancelsSecondRetryWithoutAStaleDraft | 第一次重试已执行、第二次重试待执行时 runtime reset；旧代回调不得再请求或写草稿。 | 当前 modelLifecycleRuntimeResetCancelsPendingRetryOnce 在现行唯一重试仍排队时 reset，断言取消终态、无额外调用、无草稿；现行 cap 下第二次重试待执行不可达。EQUIVALENT_MERGED：同一 generation 失效后阻止待执行模型重试/旧草稿的失败边界由现行可达的一次重试覆盖；不核销三次重试次数冲突（#3）。 |
| 12 | VisibleDraftFlowTest.secondEmptyRetryCancelsIfUserEditsComposer | 第一次重试执行后，用户在下一次重试前输入文本；不得覆盖用户输入或再次请求模型。 | 当前 modelLifecycleComposerChangeCancelsWithoutAdditionalModelCall 在现行唯一重试排队期间修改输入框，断言取消、模型调用不增加、用户文本保留。EQUIVALENT_MERGED：同一输入框变化取消待执行重试的边界由现行可达阶段覆盖；不核销重试预算冲突（#3）。 |
| 13 | MomoSayHiP4RegressionTest.deferralDoesNotConsumeSwipeAndNewRunCannotInheritPreviousRetryHold | 明确未派发不消耗一次已完成滑动机会；停止/新运行必须清理旧 hold，旧 generation 回调不能授权新运行。历史用例还要求同一窗口第二次 deferral 后保持阻塞。 | 当前 MomoIdentityProfileRecoveryTest 覆盖 REJECTED/DEFERRED 属于未执行、完成滑动预算未消耗及 gate reset；MomoReceivedGreetingsProtectionTest.runResetAndDuplicateTerminalCannotReleaseNewRequest覆盖的是列表入口控制器，不是档案页 retry gate，故本次未找到旧档案页回调代次隔离的等效测试。现行 gate 对同窗口只施加有界退避，时间到后可重新探测，不必等窗口变化。CONTRACT_CONFLICT：同窗口第二次 deferral 的阻塞时限改变；旧档案页代次隔离断言也未在现行直接映射中找到。 |
| 14 | MomoSayHiProfileDeferredRetryGateTest.secondDeferralSuspendsRepeatedRequestsUntilWindowEvidenceChanges | 同窗口两次不同 request deferral 后，即使等待很久也不再尝试；须窗口 generation/Activity 证据改变才释放。 | 当前 MomoSayHiProfileDeferredRetryGate.mayAttempt 按失败次数实行有界回退；repeatedUnsubmittedSwipesRecoverOnTheSameWindowAfterBoundedWait 明确断言同窗口等待后可再试。CONTRACT_CONFLICT：现行测试直接验证与历史相反的契约。 |

## 需用户裁决的冲突

1. C-01 私聊未知结构行：继续拒绝搜索（维持历史 fail-closed），或批准当前“一次有界只读搜索，随后必须重新读取”的窄化行为。
2. C-02–C-10 模型空输出恢复：恢复历史“两次重试/第三次 DeepSeek 纯文本调用及提供方模式”，或明确批准现行“一次重试/第二次无结果走本地保守回复”。需特别确认 OpenAI 重试使用 SIMPLE_JSON 是否可接受，以及本地保守回复发送是否符合 #9 的无发送历史要求。
3. C-13–C-14 招呼档案滑动门控：同窗口反复未派发后永久等窗口证据变化（历史），或允许有界退避后重新探测（现行）。C-13还包含跨运行隔离和滑动预算断言，当前这些子保护有现行覆盖；C-14是独立 gate 行为，不把两条历史身份重复核销。

本记录不替用户选择冲突契约。未经确认，不改生产代码、不放宽/删除原断言，不把 CONTRACT_CONFLICT 当成保护已恢复。

## 源码定位（审计提交前 PP-DEV HEAD）

- 现行生产：business/src/main/kotlin/com/freedom/features/aireply/PrivateDetailMessageSearchPolicy.kt；business/src/main/kotlin/com/freedom/features/aireply/ai/AiReplyDraftCoordinator.kt（MAX_EMPTY_MODEL_RETRIES、重试模式与保守回复）；app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiProfileDeferredRetryGate.kt。
- 现行合并测试：business/src/test/kotlin/com/freedom/features/aireply/ai/AiReplyDecisionAndDraftProtectionTest.kt；app/src/test/java/com/freedom/adapters/social/momo/MomoIdentityProfileRecoveryTest.kt。
- 历史测试从固定旧提交 SHA 只读；没有切换或写入其他分支。
