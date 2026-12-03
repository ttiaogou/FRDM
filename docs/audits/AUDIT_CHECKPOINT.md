# AUDIT_CHECKPOINT — PP 当前治理检查点

## 已验收基线

- 仓库 `ttiaogou/FRDM`；仅授权 `PP-DEV`。本轮提交前 HEAD `0d41b0920c630dbc22b734ef6b6abfe87f6e1265`、tree `f9127d01407b2aaa29f3accefc56ba0ed02c05dd`；历史只读来源 `19ab9864023fe459537868f44668da3e59ae2f8e`。
- [CI 46929542388](https://github.com/ttiaogou/FRDM/actions/runs/46929542388) success；原始 Gradle XML 核实 1331/1331 唯一测试身份全部通过，前轮67个迁移项67/67。架构检测及 Freedom/OCR APK 构建通过，真机 NOT_RUN。[前轮固定检查点](https://github.com/ttiaogou/FRDM/blob/0d41b0920c630dbc22b734ef6b6abfe87f6e1265/docs/audits/AUDIT_CHECKPOINT.md)。

## 当前任务

- BGP-AUD-001（OPEN / VERIFY_PENDING）：第三阶段第一次剩余有效测试集中迁移。本轮用户明确授权提交已暂存的1080个运行时/组件测试，保留原有职责体系、三条黄金入口、原始测试断言及夹具；不提前开展后续静态检测、等效候选、契约裁决或结构收敛。
- 基线冻结台账2651项；本轮输入逐用例暂存台账 SHA-256 `35a1c77640f0ed90cf82dca939a4c7bc7ab79d162116d77e1e4d2b9ee0f2619c`。前轮原始执行报告已核对，67项由待CI转为MIGRATED；本轮1080项仅源码迁移提交，CI待验，不标记保护核销。
- 1080个唯一历史身份：A03=14、A04=97、A05=168、B01=512、B02=84、B03=39、B04=12、B05=67、B06=19、B07=68。修改9个现有测试文件，新增17个职责文件，均在原模块内。将混入私聊目标的62个纯架构/浏览用例整类归回A03/A04/A05/B03；59个B02关联用例保留在共享B01夹具测试类中，逐用例主职责仍为B02、文件归属B01并登记greetings能力关联，不拆断共享复合场景。
- 新文件仅为模块内缺少对应包/职责落点的历史保护提供承载，现行准入登记仅追加17条路径；证据manifest仅新增1080个执行身份及能力关联，保留原有检测、门禁、黄金闭环和已验收映射；不修改生产源码、CI、Gradle、算法、配置、断言预期，不退役或忽略测试。
- [CI 46935115851](https://github.com/ttiaogou/FRDM/actions/runs/46935115851) 实际结果：架构硬检测、Freedom/OCR APK 构建PASS；business:compileTestKotlin 与 app:compileDebugUnitTestKotlin 失败，行为断言尚无全量执行证据。修复基线 `7106b142644d60b21841f22f7410b9c0469b8b9f`；仅4个测试文件：BrowseGoldenClosureTest 补13处现行导航验证超时参数（沿用现有100L测试夹具），PrivateMessagesGoldenClosureTest 将已有原始设备行投影夹具移为文件内共享函数并修复旧类引用，MomoIdentityProfileRecoveryTest 补6处5000L资料返回测试超时参数、将旧独立返回发布/布尔字段夹具适配为现行原子完成接口的真实返回凭证（未确认返回不发布，确认返回后一次性消费，原断言保留并新增2条注册成功检查），RunDiagnosticsStabilityTest 两处编码lambda使用显式encode参数。原测试身份不变，无断言数量减少，无生产、CI、准入、证据门禁变更。旧 observed-detail 独立发布曾以身份已验证为条件，现行原子接口以真实返回证明独立发布，身份结果与返回凭证分离；差异保留在历史源码，后续契约复核，不以此次编译适配宣称等效核销。新CI待验证，超大共享类留待第五阶段。
- 冻结分母2651：185 ALREADY_MIGRATED，1071 MIGRATED（前轮CI PASS），2 EQUIVALENT_MERGED，1080 SOURCE_MIGRATED_CI_PENDING，111 静态及混合检测默认候选，152方法体匹配夹具待核、22同名改写待核、12历史映射待核、2相似候选，12明确冲突、2疑似冲突。原契约冲突证据见[前轮固定检查点](https://github.com/ttiaogou/FRDM/blob/0d41b0920c630dbc22b734ef6b6abfe87f6e1265/docs/audits/AUDIT_CHECKPOINT.md)。
- 第三阶段第一次尚剩111条静态/混合检测；随后第二次188条等效候选，第三次14条冲突候选及阶段总复核。不得提前核销，不重复迁移已提交用例。
- [CI 46936426711](https://github.com/ttiaogou/FRDM/actions/runs/46936426711) 编译、架构检测、双APK PASS；business 1040执行/9失败，app 943执行/5失败。实际14失败按以下证据处理；历史断言全部保留，不能以修改预期值获取绿灯。
  - 测试夹具（1）：D02RRecoveryNodeEvidenceTest#sameNodeStructureIsRetainedAfterExactRecoveryProof，旧节点证据未传触发序号、包名、Activity，无法匹配现行 RunIncidentEvidenceStore.recordPageEvidence (132–201) 的严格事件关联并产生 POST_RECOVERY；补齐真实关联元数据、现行 RECOVERY_TRANSACTION_OPENED 及脱敏快照参数，原5处有效断言（含阶段映射）不变。待CI。
  - CONTRACT_CONFLICT（6，候选待裁决）：VisibleDraftFlowTest#deepSeekEmptyOutputRetryKeepsTheOriginalTaskIdentityAndStrictParsing、#recoveredUnconfirmedOrUnknownSendNeverRewritesAfterRuntimeRecreation、#modelLifecycleRuntimeResetCancelsPendingRetryOnce；AiModelFailureDiagnosticsTest#realHttp200ThreeEmptyResponsesUseConservativeFallbackAndAwaitConfirmation、#realHttp200BlankThenNullThenValidJsonUsesFinalDeepSeekCompatibilityOnly、#reasoningOnlyThenStructuredPhoneDraftUsesConservativeFallback。历史要求初次+两次重试（2500/6000ms、STRICT_JSON/SIMPLE_JSON/PLAIN_TEXT）；现行 AiReplyDraftCoordinator.MAX_EMPTY_MODEL_RETRIES=1、实际2次，第二次重试取消事件/第三次模式不可达；与前轮已登记空输出契约同类，保留安全与幂等检查，需裁决次数及后续等效场景，禁止改预期或生产配置。
  - CONTRACT_CONFLICT（3，候选待裁决）：VisibleDraftFlowTest#nonReplyDecisionLogsExplanationWithoutWritingOrLeakingPhoneNumber、#modelWaitWithTechnicalLookingReasonNeverSchedulesTechnicalRetry、#p3InvalidModelProtocolNeverLeaksDraftOrStartsSend。历史要求有效WAIT/无效协议不发起第二次模型提交（单次详情、调用次数=1）；现行 AiReplyDraftCoordinator 876–979、1035–1067 对无可用内容/有效无发送决策做一次再提交；CI实测单一匹配日志变多、调用次数2。是否授权现行行为需裁决，隐私断言不得放宽。
  - CONTRACT_CONFLICT（1）：VisibleDraftFlowTest#rejectedSegmentPersistenceNeverAdvancesNextMessage，历史拒绝SENT写入时 UNKNOWN，现行 AiReplyDraftCoordinator 2172–2259、2349 起保留同一收据、WAITING并禁止输入/发送/返回直到持久化确认；实测 WAITING，未证明后续安全性退化，需裁决恢复契约并保留禁止下一段断言。
  - CONTRACT_CONFLICT（1）：D02RIncidentExportTest#exportsTrueProducerReferencesAndDecisionsWithNoExtraImageCopy，历史 LAST_KNOWN 来源回调引用即 screenshot.status=SOURCE_CALLBACK_REFERENCED；现行 RunIncidentAiExport 127–177 要求现场截图文件与触发窗口匹配才认定 CAPTURED，无实际现场截图则 MISSING，引用仍保留。符合14分片现场证据原则，需裁决旧状态契约，禁止伪造截图。
  - 生产隐私缺陷（2，已提交日志修复、待CI验证）：VisibleDraftFlowTest#modelOutputCategoriesCoverValidAndInvalidDecisionsWithoutRawExplanation、#p3LogsNeverExposeFreeModelReasonModelNameOrConversationIdentity；CI隐私 assertFalse失败；AiReplyDraftCoordinator 1024–1041、1055–1057 直接输出 rawReason/rawReasonDetail 或 reason/reasonDetail，违反12分片脱敏及最小必要原则；已在 `9fdd5f9d6846f838dc91c17db98d911d96c32f01` 修复三处原文日志输出，未修改测试预期，待CI验证。上述WAIT详情测试还关联该风险。
- 本次仅修复1个节点证据夹具测试，11个新运行时契约冲突候选及2个隐私缺陷候选仍为已提交未核销1080项的子集，不与原14个未迁移冲突重复相加；待裁决前保留执行，不删除/忽略/降低门禁。新CI待验证，预计仍有失败，禁止宣称全绿。
- 后续CI修复基线 `38c5a05a2fa89ff90fca9536847627be1d8d2096`：用户要求优先处理CI阻塞，暂缓其余迁移。修复 AiReplyDraftCoordinator 三处诊断日志直接输出模型理由及详情的问题，沿现有 reasonHash、详情存在性/长度字段记录，保留现有调用链、重试、发送、安全断言及全部测试身份。涉及私聊和招呼共享模型决策链路；生产日志修复待CI，11项契约差异仍未裁决，不宣称全绿。
- CI触发核验：`38c5a05a2fa89ff90fca9536847627be1d8d2096` 与 `9fdd5f9d6846f838dc91c17db98d911d96c32f01` 未查到对应 Actions 运行；现有 Freedom CI 已支持所有分支 push 和 workflow_dispatch，无需修改工作流。按用户授权仅在 PP-DEV 通过 Contents API 更新本检查点，重新尝试触发现有完整CI；不以旧 SHA 的重跑替代新 HEAD 验证，实际运行结果待核实。
- [CI 46942196628 / #1358](https://github.com/ttiaogou/FRDM/actions/runs/46942196628)，HEAD `9c6bde085a3e4bbe405e77f9371d977e248bad57`：架构、编译、双APK PASS；business 1040/8失败，app 943/4失败。此前节点关联夹具及 p3LogsNeverExposeFreeModelReasonModelNameOrConversationIdentity 不再失败；modelOutputCategoriesCoverValidAndInvalidDecisionsWithoutRawExplanation 及 nonReplyDecisionLogsExplanationWithoutWritingOrLeakingPhoneNumber 现均因 single 匹配多次模型调用抛异常。本轮仅适配这两个诊断测试的事件粒度：真实模型调用数与对应分类/详情日志数量及请求ID逐项一致、遍历每条日志保留原字段断言、补全日志脱敏及无效协议不得产生有效详情断言，原草稿预期不变；不裁决或修改模型调用次数、持久化、截图契约，剩余10项冲突仍BLOCKED，新增修复待CI。不重复迁移历史测试。
- [CI 46944010179 / #1359](https://github.com/ttiaogou/FRDM/actions/runs/46944010179)，HEAD `9cb29d61b4c610cc4930d391083c3aad64d60d3f`：两项日志测试PASS，架构/编译/双APK PASS；business 1040/6失败，app 943/4失败，无新增失败。用户明确授权现行契约适配剩余10项历史测试，保持测试身份和独立安全保护。原失败及断言见该固定HEAD及前述CI。仅两份测试文件适配：① deepSeekEmptyOutputRetryKeepsTheOriginalTaskIdentityAndStrictParsing / recoveredUnconfirmedOrUnknownSendNeverRewritesAfterRuntimeRecreation / modelLifecycleRuntimeResetCancelsPendingRetryOnce：单次2500ms重试、STRICT_JSON→SIMPLE_JSON、相同任务/请求、取消尚未执行重试且不写入；保留运行时重建后禁止重发。② realHttp200ThreeEmptyResponsesUseConservativeFallbackAndAwaitConfirmation / realHttp200BlankThenNullThenValidJsonUsesFinalDeepSeekCompatibilityOnly / reasoningOnlyThenStructuredPhoneDraftUsesConservativeFallback：真实HTTP两次上限，第三响应作为禁止调用的探针，补两种空输出后有效JSON恢复及实际第二次不安全号码拒绝，保留隐私、唯一发送、确认门禁。③ modelWaitWithTechnicalLookingReasonNeverSchedulesTechnicalRetry / p3InvalidModelProtocolNeverLeaksDraftOrStartsSend：区别有效WAIT二次业务提交与技术重试，首轮无写入、同一请求、无第三次提交、不泄露无效草稿；保持原保守草稿预期。④ rejectedSegmentPersistenceNeverAdvancesNextMessage：WAITING期间重复观察也不写、不发下一段、不释放返回门禁。⑤ exportsTrueProducerReferencesAndDecisionsWithNoExtraImageCopy：保留LAST_KNOWN引用、OCR引用及决策证据，缺现场截图明确MISSING和原因、不生成虚假文件。用户要求切换Contents API提交方式，工具仅支持单文件写入，按文件连续提交并核验最终HEAD；不改生产、CI、测试准入及门禁，不新增或删除测试身份。新CI及等效保护执行证据待验，未核销1080项；剩余313项未施工。
- [CI 46946182216 / #1361](https://github.com/ttiaogou/FRDM/actions/runs/46946182216)，HEAD `75b8113e3ed67e2796babfc93a079308f5d9d15c`：完整CI PASS，前轮1080项迁移的工程门禁通过；历史逐身份最终核销仍按原方案办理。
- 用户授权第三阶段第一次的剩余111项静态及混合检测。此次部分施工：六个历史BoundaryTest文件的56项，及 ArchitectureBoundaryTest 中10项，合计66项迁移源码；原身份以现有职责文件中的 `原类#原方法` 注释逐项保留，65项静态检测与1项实际整数输入组件测试。原静态条件按现行生产路径核对；其中跨模块目录扫描10项仍需实际CI执行验证，另55项静态条件在读取当前源码后逐项核对。实际整数输入测试保留Kotlin执行，不用字符串检测代替。图片浏览验证迁移到现行验证owner并禁止回调越权；配置保存检测跟随现行异步链路并保留成功/失败和授权顺序；模块扫描保留原目录范围并加非空门禁。未新增测试文件、辅助体系，未改生产代码、CI配置、Gradle、准入及门禁。66项源码已提交，完整CI及等效执行证据待验，不宣称第三阶段第一次完成。
- [CI 46952757178 / #1374](https://github.com/ttiaogou/FRDM/actions/runs/46952757178)，HEAD `c99d87fefe07bb1e161c2d96a81e391703d40a3b`：push 自动触发，完整 CI PASS（架构、动作安全和业务闭环、双 APK），前66项通过工程门禁；逐身份最终核销仍待第三阶段总复核。
- 续接用户授权，剩余45项 ArchitectureBoundaryTest 源码已迁入现有职责文件：A01 模块边界4，A02 职责2，A03 入口8，A04 观察5，A05 生命周期4，A06 手势15，A07 AI职责3，A09 观测2，A10 工程交付1，另1项原观察路由组件回归保留在现有 Kotlin 文件。原类#原方法注释逐项对应历史固定 SHA，连同前10项共55个身份，差集为空且无重复；六份历史文件56项与大型架构文件55项合计111项源码迁移完成。剩余45项保留旧静态约束，按现行物理模块路径扫描并加非空保护；两项资料页滑动检测适配共享结果结算（完成才消耗、明确未执行可重试、未知不盲目重放），保留旧身份窗口、ID读取顺序、返回及安全条件。原路由行为用例保持真实 Kotlin 执行。CI 门禁检测验证原工作流结构，不改工作流。未增删测试文件、未改生产、Gradle、准入或门禁配置。此次45项源码及映射核对完成。[CI #1376 / 46956613927](https://github.com/ttiaogou/FRDM/actions/runs/46956613927)（`129b5ca6c303fa86a64ab45dd311c2d1ddda9749`）push 自动触发，动作安全/业务闭环 PASS；架构 unittest 284/285，唯一失败为 momoPrivateProfileUsesSameIdAndWindowSafetyBeforeOriginalChatTitleBinding 的历史方法结束边界失效，双 APK 未执行。仅修正现有测试截取边界为实际相邻定义 submitInboxIdentityProfileBack；所有原断言及严格边界检查保留。对固定源码等价谓词检查45项通过，临时源码退化探针拦截旧边界缺失、解析前窗口校验移除、原标题校验移除、错误消耗滑动次数及 DEFERRED 误判完成；非 Python unittest/CI 实际执行证据。修复后 CI、独立退化拦截完整证明及最终核销待验，不提前核销。历史111项不再有未施工源码候选，下一次188项等效及14项冲突共202项尚未处理；未提前开展。冻结分母2651不变。
- [CI #1377 / 46957712077](https://github.com/ttiaogou/FRDM/actions/runs/46957712077) 固定 HEAD `2eba05ab9de03abc920b887924f577814e71211d`，push，完整PASS；实际Gradle XML artifact 15645983675：2413/2413唯一Kotlin身份PASS，架构job 143736605823：285/285 PASS；第一轮111项迁移工程验证通过，逐身份最终核销尚未开展。第二次复核冻结历史188候选（原台账SHA-256 `aca80a961cb7682e7812ad060814fec06414366e74feef58729be74b9273f2b6`，历史只读 `19ab9864023fe459537868f44668da3e59ae2f8e`），176个Kotlin目标唯一且XML PASS、12个Python目标日志逐项ok；未发现不同于目标的旧Kotlin身份仍重复执行。逐项审计：152同方法体候选经保留字面量的源码比较、实际使用夹具及导入/生命周期核对，具备现行等效保护证据；22改写候选中19项具备等效或增强保护证据（保留原安全断言，真实闭环/恢复/日志/持久化），2项共享Runtime委托主体及断言一致但传递夹具待复核（m01e2RecoveredCardOnlyDetailSearchesBeforeIdentityAndNeverAdmitsBusiness、l10cTwoCompleteSlicesCanAlternateAgainWithoutReplayingOldReceipts），1项旧黄金闭环readsConfirmsCountsReturnsAndContinuesToNextPrivateUser前置条件冲突：历史及现行生产defaultInterceptionThreshold=0，旧仅传imageThreshold却期待图片后启用拦截；现行零阈值确认图片后无待办，显式阈值1,1的LedgerCommitFixture仍覆盖启用分支；不得擅改生产默认值或取消旧保护。12历史映射（恢复搜索1、业务证据门禁5、APK交付6）已核对门禁/退化用例等效或增强。2相似候选中1项UNKNOWN不可重新认领等效，另1项staleRequestedIsRecoveredToUnknownAndCannotBeReclaimed原121000ms超时年龄被现行299000ms替换，现行120000ms生产门限未改；在既有staleRequestedBecomesUnknownAndCannotBeReclaimedAfterReopen内补原121000ms并保留299000ms、全部重开及拒绝认领断言，分开临时文件。184项源码等效证据+基线CI PASS、1项补保护待新CI、2共享夹具待复核、1前置条件冲突待裁决，合计188；逐项审计表PP-DEV-phase3-second-batch-review.tsv（会话交付，非仓库新增文件，SHA-256 `e6f02f7e0485cf51381163918bfa53e6029b863146e65becec7501fdb3880449`）。不提前正式核销、未删除/跳过测试，原14冲突候选不在本轮范围，冻结2651分母不变。仅修改1份既有测试文件及2份治理文件，生产/CI/门禁/配置不改，新HEAD CI PENDING。
- 当前工程验证 PENDING，真机 NOT_RUN。现有测试文件52份（架构29、行为23），17/17职责均有文件，辅助源码7份单列。

## 最近结项：测试体系重建

| 项目 | 验收结果 |
| --- | --- |
| 七阶段 | CLOSED：基线、结构、迁移、等效性、退役、回归、治理 |
| 架构测试文件 | 55 → 9；55个旧文件已退役 |
| 行为测试文件 | 11，不变；两类合计20 |
| 架构测试用例 | 171 → 174，原171条映射全部保留，新准入3项通过 |
| 等效性 | 171组 AST、19项夹具、280项依赖，无差异；独立171项通过 |
| 防膨胀 | 第15分片与现有检测器准入；无新测试文件/CI Job |
| 耗时 | 原基线119.612s → 正式切换89.539s → 最终77.056s；单次 Python 测量，不代表均值 |
| 最终 CI | 46793127678 success；起止时间差 432s（单次） |

历史证据：[收敛前完整检查点](https://github.com/ttiaogou/FRDM/blob/4dddea282444646bb7a6df8b59f0b0353488b690/docs/audits/AUDIT_CHECKPOINT.md)（含171条逐用例映射、55条退役 blob、各阶段证据）；[收敛前完整审计台账](https://github.com/ttiaogou/FRDM/blob/4dddea282444646bb7a6df8b59f0b0353488b690/docs/audits/AUDIT_REGISTER.md)（含原9条 CLOSED 事项）；[冻结原件](https://github.com/ttiaogou/FRDM/tree/1c8674fecf14b68ba09c9783f2201a03e156477d)。以上均为固定 SHA，不新增归档文件。

## 未结边界

- A08 数据与通信安全覆盖、既有9个失效职责链接、历史恢复证据不确定性及其他原问题，继续在审计台账原位跟踪，不随本次核销。
- BP-007 同步 I/O、BP-010 长期运行压力、截图实际时效/设备取证、签名/安装及 R09-F 设备清单等尚未全部验收；不以工程 CI 替代真机证据。设备矩阵及历史授权见固定历史检查点；[真机行为基线](DEVICE-ACCEPTED-BEHAVIOR-20261129.md)不变。

## 第三阶段滚动核销与第二批复核（2026-12-02）

- 复核基线：仓库 `ttiaogou/FRDM`，仅分支 `PP-DEV`，基线 HEAD `0ee6ab7a348dbeae2836a60507adff014053ee4e`。CI [#1379 / 46963090127](https://github.com/ttiaogou/FRDM/actions/runs/46963090127) 对该 HEAD 由 push 触发并成功：架构硬检测、动作安全/业务闭环、Freedom debug APK 与 OCR 插件 debug APK 均 PASS；签名密钥未配置，签名检查及候选 APK 上传按工作流条件 SKIPPED，CodeQL 与发布工作亦 SKIPPED。真机 NOT_RUN。
- 第三阶段第一次 111 项滚动核销：六份历史边界测试 56 项及历史 `ArchitectureBoundaryTest` 55 项均已迁入对应现行职责检测/用例；现有检查点保留了职责分布、历史身份映射和输入边界。CI #1377 在修正后的源码上核验 2413/2413 唯一 Kotlin 测试及 285/285 架构检测通过，#1379 再次完整执行相关门禁并通过。状态更新为 111 `MIGRATED`，不退役、不减少有效断言、不修改生产行为。会话交付的静态暂存 TSV 仍保留迁移前的 `STATIC_CONTRACT_REVIEW_PENDING`，该旧字段不是本次核销依据；本检查点按已提交源码映射及真实 CI 更新。
- 第三阶段第二批 188 项等效/重复保护复核：184 项已有逐项源码等效证据及 CI #1377；两项共享 Runtime 委托测试（`m01e2RecoveredCardOnlyDetailSearchesBeforeIdentityAndNeverAdmitsBusiness`、`l10cTwoCompleteSlicesCanAlternateAgainWithoutReplayingOldReceipts`）的原始有效断言此前已逐条核对，本轮继续核查其 `capturedScrollRecoveryFixture`、`preScrollPageRecoveryFixture`、恢复就绪探针、会话候选、观察取消和配额边界等传递依赖。历史固定源与 PP-DEV 现行定义去除缩进后相同；M01E2 卡片行的矩形输入及行分类相同。结合 CI #1377 中两个目标身份实际执行 PASS，2 项更新为等效证据成立。
- 原 121000ms 临界年龄保护已在现有 `ReplyLedgerPersistenceTest` 身份中恢复，并保留 299000ms 场景；CI #1379 通过。该项等效复核完成。
- 第二批 188 项最终滚动为 187 `EQUIVALENT_MERGED`、1 `CONTRACT_CONFLICT`。冲突项为历史 `readsConfirmsCountsReturnsAndContinuesToNextPrivateUser`：历史夹具仅设置 `imageThreshold` 却期待图片后触发拦截，而现行 `defaultInterceptionThreshold=0` 时图片不产生待办；不得改生产默认值或删改原条件。保留测试身份及现行显式阈值覆盖，提交契约裁决。
- 冲突待处理数量因此从原 14 项候选调整为 15 项（原 12 项明确冲突、2 项疑似冲突仍待总复核；另加本次识别的 1 项前置条件冲突）。登记冲突不等于保护核销，未裁决前不得宣称历史保护全部恢复。冻结历史分母仍为 2651；本次状态增量为 111 MIGRATED、187 EQUIVALENT_MERGED，1 CONTRACT_CONFLICT；没有退役项。


## 原14项历史候选逐项复核（2026-12-02）

- 范围：仅原始14项历史身份；历史只读源码基线 19ab9864023fe459537868f44668da3e59ae2f8e；现行代码与测试均以本次核对的 PP-DEV HEAD a8e19a5ee176c3b04f807359157879bd33a763f7 为准。
- 结果：12项 CONTRACT_CONFLICT 待用户裁决；2项因现行合并测试覆盖同一可达失败边界，登记 EQUIVALENT_MERGED。另一个188项批次阈值冲突独立登记，未并入这14项。
- 具体差异和每条现行测试映射见 PP-DEV-PHASE3-ORIGINAL-14-CONFLICT-REVIEW.md。
- 本轮仅更新审计记录；未改生产代码、测试断言、CI或默认配置。未运行 CI/测试；本次为源码与断言逐项只读比对。


## 第三阶段最终台账更正与第四阶段失败/契约复核（2026-12-02）

> 本节为当前权威状态，取代本文更早部分中“1080项CI待验”“111项/188项尚未处理”以及以旧阶段字段计算出的待处理数量。更早内容作为历史施工过程和当时观察保留，不再作为当前计数。

- 范围：仓库 `ttiaogou/FRDM`，只操作授权分支 `PP-DEV`。核对基线 HEAD `485070766321820675f87f63cd674c5ac1f6d385`；历史身份来源仍为固定只读提交 `19ab9864023fe459537868f44668da3e59ae2f8e`。
- 当前 CI：[#1388 / 46976383724](https://github.com/ttiaogou/FRDM/actions/runs/46976383724)，push 于上述 HEAD，结论 success。架构边界、动作安全与业务闭环、Freedom debug APK、OCR 插件 debug APK 均通过；CodeQL 和签名发布按 workflow 条件 skipped。真机 NOT_RUN。
- 对主迁移台账快照按 2,651 个历史唯一身份逐行复算，形成更正工作副本（持久化情况见本节末补充更正）；当前统计不再按过期的 `MIGRATION_CANDIDATE` 等中间状态推算：
  | 最终状态 | 数量 | 含义 |
  |---|---:|---|
  | ALREADY_MIGRATED | 185 | 原有现行保护已覆盖 |
  | MIGRATED | 2,251 | 历史测试已迁入现行职责且有工程验证证据 |
  | EQUIVALENT_MERGED | 191 | 逐项复核后由现行测试/检测等效覆盖 |
  | CONTRACT_CONFLICT | 24 | 已归类、未裁决，**不算保护核销** |
  | PENDING | 0 | 无未归类/未处理历史身份 |
  | RETIRED_APPROVED | 0 | 无授权退役 |
  | **合计** | **2,651** | 每个历史身份只计一次 |
- 因此，历史身份归类已完成，但历史保护尚未全部核销：24项契约冲突等待用户裁决。未更改生产代码、测试预期、默认配置或安全门禁。
- 24项的逐项原要求、现行实际行为、生产依据、规范依据和建议处置见 [第四阶段契约冲突清单](PP-DEV-PHASE4-CONTRACT-CONFLICTS.md)。原14项中12项冲突、2项等效合并；后续11项模型/持久化/截图冲突和1项黄金闭环默认阈值冲突共同补入独立清单。
- 阶段失败台账见 [第四阶段生产缺陷清单](PP-DEV-PHASE4-PRODUCTION-DEFECTS.md)：两项历史日志隐私缺陷已在 `9fdd5f9d6846f838dc91c17db98d911d96c32f01` 修复，#1377/#1379/#1388 验证；当前 OPEN 生产缺陷为0。退役候选为0，依据见 [第四阶段退役候选清单](PP-DEV-PHASE4-RETIREMENT-CANDIDATES.md)。
- 更正工作副本中的中间状态字段已按身份更新；复算分布为 185 ALREADY_MIGRATED、2,251 MIGRATED、191 EQUIVALENT_MERGED、24 CONTRACT_CONFLICT，合计2,651；没有 PENDING。工作副本 TSV SHA-256 `1029eb4825328f38b0f53edee64aa53f433fda01ae21b58d1d40864c9e65b221`。
- 本轮使用已完成的 PP-DEV 全量 CI #1388 作为统一工程验证，不为重复获得绿灯而重跑。CI 未替代真机业务验收；本次未做设备验收，历史保护是否完全恢复仍受24项裁决阻塞。

## 台账持久化状态补充更正（2026-12-02）

- 上一节的 2,651 项分布及 SHA-256 来自已物化并逐行复算的本地工作副本（SHA-256 `1029eb4825328f38b0f53edee64aa53f433fda01ae21b58d1d40864c9e65b221`），不是 Library 原件的已保存新版本。
- Library 主 TSV 替换工具报告失败；随后读取到的原件仍为 3,840,929 bytes，`modified_at=2026-12-02T16:54:31.952886Z`，与写入前一致。依文件写回规则，本轮不重试结果不确定的写入。
- 因此，2,651项复算结果是可审阅的更正工作副本；Library 主文件仍保留旧中间状态。旧状态不得作为继续迁移依据。本次阶段核对已完成，但主台账的持久化更新未完成。

## 第五阶段测试结构收敛（第一批，2026-12-02）

- 基线：`PP-DEV` HEAD `1f527db8209173997a6b8c165b17cd56dcf77f24`；历史冲突仍有24项等待裁决。本批不触碰这些冲突的方法、断言、生产契约或默认配置。
- 结构审计发现 `PrivateMessagesGoldenClosureTest.kt` 实际承载多个顶层测试套件：约 1,073,127 字符，除私聊黄金入口外还混入解析、消息列表边界、任务遍历、消息读取协调器及观测 Runtime 回归。该文件名与 B01 主闭环角色不匹配其全部内容，独立维护与定位失败成本较高。
- 仅做源码原样搬移，测试类名、方法、夹具、输入、断言与注释文本保持；全文件 `@Test` 标记 token 前后均为522（这是静态标记数，不冒充执行用例数）。`PrivateMessagesGoldenClosureTest` 主入口、`GoldenRuntimeFailureInjections` 及其所需的两个文件级 helper 留在原文件；12个私聊消息解析、读取、遍历与边界支撑套件归入现有 `BusinessMessageSessionProtectionTest.kt`；`AiReplyObservationRuntimeTest` 及专属文件级 helper 搬至新职责文件 `business/src/test/kotlin/com/freedom/features/aireply/AiReplyObservationRuntimeProtectionTest.kt`。新文件只承载无法与其他现存文件合并而保持独立职责的 Runtime 回归套件。
- 变更后的原闭环文件约236,041字符；现有消息会话文件由70,733增至324,649字符；新 Runtime 文件约598,234字符。测试源码路径总数从53增至54；不为满足30–50组织目标强行合并无关职责。A01–B07既有职责注册保留，并将新文件登记到 B01；没有删除测试文件或改变业务能力映射身份。
- 当前 `android-build.yml` 已以一次 Gradle 调用执行全部模块测试，并行构建两个 APK；基线 CI #1394 在变更前已通过。没有发现可安全减少的重复构建任务，本批不改 CI 调度。等效去重、重复夹具抽取及参数化合并仅在逐场景/断言核实等效后继续处理；本批只是结构搬移，不计作 `EQUIVALENT_MERGED`。
- 本提交后的完整架构检测、Kotlin/Android 测试及 APK 验证以新 HEAD 的 CI 结果为准；真机测试仍独立记录。

### 第五阶段第一批 CI 编译反馈（2026-12-02）

- CI #1395 / run 46986214588 对结构搬移提交 `bd5d86acbcddb1283756b1b181eeaf863ab07d16`：架构检测 PASS，Kotlin 测试编译失败，定位为新文件调用旧文件级 `private fun cardOnlySearchBatch`；Freedom 与 OCR debug APK 构建均 PASS。没有发现断言或行为失败，因为 business 测试源码未完成编译。
- 修正仅将该既有测试 helper 的可见范围从文件私有调整为 business test source-set 内部可见，函数体与输入/结果不变；不改生产代码、测试方法、夹具数据或断言。下一次 CI 结果待核。


### 第五阶段第二批夹具核验与CI（2026-12-03）

- CI #1396 / run 46987127371 对修正提交 `c731fa51311415d26e00fddac38b334ae67c83bb` 完整成功：架构边界、全模块行为/手势测试、Freedom debug APK、OCR 插件 debug APK 均 PASS；CodeQL 按条件跳过。第一批跨文件 helper 可见性问题已由该运行验证通过。
- 全仓比对发现多组同名测试夹具，但相同类体分属不同外层测试类，部分还暴露嵌套类型或不同调度/取消语义；未按类名相同做抽取。gesture-runtime 两个 `FakeTaskScheduler` 实现不同，也保留。
- 仅确认并准备处理 AI transport 安全测试文件内两份完全相同、无外层状态捕获的 `FakeConnection`。抽取到同文件私有顶层 fixture；18 个测试方法名称、输入和断言保持原样，测试标注数18不变。待本提交 CI 复验。
- 第五阶段尚未完成；参数化合并、重复场景/断言审查及 CI 效率复核仍需逐项有证据处理。24 项契约冲突保持待裁决，未触碰；没有生产代码变更。


### 第五阶段第二批验证结论与第三批（2026-12-03）

- CI #1397 / run 47027773915 对提交 `e0b6b23a3502c879b845da92a5d37cc7a320b292` 完整成功：架构边界、全模块测试、Freedom debug APK、OCR 插件 debug APK 均 PASS；CodeQL 与 APK 发布按分支条件跳过。
- 第三批仅提取两个完全等价的同文件私有 fixture：RunSession 测试内两个 `FakeState`（按空白规范化后完全相同，均只写入各自实例的运行请求状态和写入轨迹）；ReplyLedgerPersistence 测试内两个 `JvmCipher`（类体完全相同，构造参数和每次实例的 AES/GCM 状态保持独立）。各自保留原类名，改为文件私有定义，减少重复定义。
- 相关测试方法与断言原样保留：RunSession 文件47项、ReplyLedger 文件35项，合计82项 `@Test`；仅 fixture 声明移动，不合并测试场景。待本提交 CI 验证。
- 第五阶段仍未完结；重复场景/断言、参数化及 CI 效率的余项仍须审计，未证明安全的相似 fixture 保持原状。24项待裁决冲突未改动。


### 第五阶段第三批CI失败与修正（2026-12-03）

- CI #1398 / run 47028503705 在 `app:compileDebugUnitTestKotlin` 失败，未进入测试执行。架构检查及 OCR APK 已通过；Freedom APK 在该时点仍运行。
- 根因是夹具抽取生成器定位错误：对已包含类开括号的匹配结果又向后查找了下一个 `{`，实际截断了嵌套 `FakeState`、`JvmCipher` 类体并留下错误结构。不是测试断言失败，也未涉及生产源码。
- 后续修正从 CI 基线 `e0b6b23a3502c879b845da92a5d37cc7a320b292` 恢复原始两个测试文件，按类开括号配对完整提取，并保留原测试类边界与 KDoc 归属。测试方法与断言不变；RunSession 47项、ReplyLedger 35项。修正提交的 CI 待验证。


### 第五阶段第四批等效收敛（2026-12-03）

- 修正提交 `6cf0cda0a065df27584fb91aaf1eff5ff4ce08bf` 的 CI #1400 / run 47029420219 完整成功：架构边界、全模块测试、Freedom debug APK、OCR 插件 debug APK 均 PASS；CodeQL与发布按PP-DEV条件跳过。第三批夹具抽取编译/验证已修复。
- 本批在现有职责文件内提取完全相同夹具：Momo招呼测试 `InMemoryRepository` 3份合1、`FakeScheduler` 2份合1；B01消息会话与私聊闭环中的 `TestMessagePort` 四份合为一个现存B01文件内 `internal` fixture，跨文件引用统一到该同一实现。对象实例仍由原测试分别创建，所有测试方法与断言保留。
- 对全仓完全相同的测试方法体再次核验，确认同一 `AiReplyObservationRuntimeTest` 内三次UNKNOWN点击重复场景和启动期文本变更/滚动重复场景使用同一 helper、同一事件序列和同一断言。以 `EQUIVALENT_MERGED` 记录：`unknownInteractionDoesNotStartManualHandoffEscalation`、`eventBurstDoesNotCreateAQuietPeriodTaskGate` → `threeUnknownClicksDoNotTriggerTaskProtection`；`unknownPageEventsDoNotChangeTheCurrentTaskLease` → `unknownStartupPageEventsDoNotCreateLegacyHold`。共移除3个重复 `@Test` 副本；该源从230降至227，其余测试方法顺序不变。
- 本批四个测试文件总计从747降至744个 `@Test` 标注；测试源文件数量不变，没有更改生产代码、三条闭环入口或24项待裁决冲突。待本提交CI复验。
- CI审查确认：所有模块测试仍仅由一次Gradle调用执行；架构门禁与测试并行，两个APK构建并行。额外Gradle构建没有可证明的重复执行可删除；合并任务会牺牲并行及独立门禁且无测量数据支持，本轮不改工作流。参数化及其他相似但输入/失败边界不同的场景继续保留审查。


### 第五阶段第四批 CI 门禁映射修正（2026-12-03）

- CI #1402 / run 47030646366 对 HEAD `c74dbd6f9d3ff0a7a651a0199b200888e9c84f03` 的架构检测、全模块 Gradle 测试及 Freedom/OCR debug APK 均通过；业务证据门禁失败。失败不是测试断言或执行失败，而是 `component_cases` 仍要求三项已合并副本的方法名。
- 三项原方法与现存代表用例位于同一 `AiReplyObservationRuntimeTest`，逐项使用相同 helper、事件序列和断言：两项映射至 `threeUnknownClicksDoNotTriggerTaskProtection`，一项映射至 `unknownStartupPageEventsDoNotCreateLegacyHold`。两个代表用例已在 component evidence 中要求并通过执行。
- 修正只从 `business_capability_evidence.json` 移除三个已删除的重复方法名；代表用例要求保持，CI 验证器、测试、断言、生产代码和24项契约冲突均未改。修正后的全量 CI 待执行。


### 第五阶段第五批重复夹具收敛（2026-12-03）

- 基线：仓库 `ttiaogou/FRDM`，仅操作 `PP-DEV`，HEAD `d64bccd935e81115ea3e5e1ac4a15ab0d66f929d`。该基线相对上一已验证提交只增加规范文件，测试候选未变。
- 对10组同文件夹具逐一提取完整类体并按行首缩进规范化比较；每组两个定义的类体一致，无外层状态捕获。状态字段仍由各测试单独创建的夹具实例持有；显式输入（Gesture 的事件列表、visualizer 参数）仍由调用测试提供。Browse scheduler 内部 `Entry` 类型及取消/回放实现保留。
- 收敛内容：
  - `MomoPrivateFollowUpRecoveryTest.kt`：`Field` 2→1。
  - `BrowseGoldenClosureTest.kt`：`ManualTaskScheduler` 2→1（保留 `Entry` 类型及取消行为）。
  - `BusinessMessageSessionProtectionTest.kt`：`FakeRepository` 2→1。
  - `AiReplyDecisionAndDraftProtectionTest.kt`：`Scheduler`、`Input`、`Send` 各 2→1。
  - `GestureRuntimeProtectionTest.kt`：`RecordingExecutor`、`FakeTaskScheduler`、`FakeDispatcher`、`FakeVisualizer` 各 2→1。
- 每份文件只保留一个文件私有顶层实现，移除重复嵌套声明；没有增加或删除测试源码路径。五个文件的 `@Test` 标注数分别保持 92、132、245、199、77（合计745，静态标记数量，不冒充实际执行用例数）；测试方法名、场景、输入、断言及各自新建夹具实例均未改。
- 未修改生产代码、CI 验证器、黄金闭环或24项待裁决冲突。CI #1403 对父提交 `b4d6c2083a01eb5928e09f960de3990e500a299b` 完整通过；本批新提交的完整 CI 待验证。参数化、重复断言及其余场景审计未完成，阶段未宣告结束。


### 第五阶段完整性门禁修正（2026-12-03）

- CI #1424 / run 47059732587 中全模块 Gradle 测试与业务证据门禁通过；架构门禁因两项工程验证测试失败，指出近期加入的 `docs/agent/parts/00-架构冻结与强制约束.md` 未纳入现行完整性模型（现行模型只登记01–15，并要求索引链接严格对应这15项）。Freedom/OCR APK因架构依赖失败而跳过。
- 按用户单独授权，将00作为全局约束分片单独纳入完整性清单，独立校验固定路径、字节数、SHA-256、实际文件存在及 `AGENTS.md` 索引位置；仍要求01–15按序且仅各链接一次。00不拼接进active manual；01–15哈希、顺序和拼接结果均保持原规则。
- 更新范围仅为 `tools/architecture/verify_boundaries.py`、其完整性回归测试和 `docs/agent/INTEGRITY.json`；未改 `AGENTS.md`、00/01–15规范分片或其它生产/测试行为。新增回归覆盖00内容篡改、缺失、清单移除及索引漏链。修正提交的全量CI待核验。


### 第五阶段第六批：复验结果与未厘清项（2026-12-03）

- 基线提交：`774961b31d2c1a14f16984e9281f361aa09e7621`，仓库 `ttiaogou/FRDM`，操作分支 `PP-DEV`。
- OCR 三项不同标记输入仍分别由原测试方法执行；只提取共同的 `AMBIGUOUS` 断言辅助，静态 `@Test` 数量保持127。生产代码、测试输入、预期、方法身份和业务证据映射未变。
- CI #1430 首次全模块 Gradle 任务因 Maven Central 返回 HTTP 429 未能完成；只重跑失败的 Group 2–3 后全量成功。最终 run `47065218120`：架构检查、全模块测试、Freedom debug APK、OCR plugin debug APK 均通过；CodeQL 和发布按 PP-DEV 条件跳过。
- AI 回复的两个同体测试仍为 OPEN/CANDIDATE：第二个测试名提到新 owner/未确认 segment，但体内没有相应输入和断言。两测试均保留；其原保护意图及是否可等效合并待查明后处理。
- 第五阶段参数化、重复断言与剩余场景审计未全部完成；不得据此宣告阶段结束。
