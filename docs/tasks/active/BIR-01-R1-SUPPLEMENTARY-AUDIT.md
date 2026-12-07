# BIR-01-R1 补充审计与施工计划

## 结论

**BLOCKED** — 补充审计的源码映射、归属裁决和后续执行清单已形成；但还不能把方案标成可直接执行：①完整 JVM/编译器引用图和所有 fixture/外部消费者合同未在本只读审计中运行确认；②旧 greeting journal/checkpoint 与历史诊断导出的保留/迁移期限没有数据所有者决定；③后续实施（尤其 API seam 与 golden closure 范围变化）须另行授权。最小裁决列于 §10。没有生产代码、测试、规范、配置或业务数据被修改/删除。

## 1. 基线、安全与继承

- Repository: `ttiaogou/FRDM`; branch: `PP-DEV`; remote `origin`; audit HEAD/tree: `e1bc4ed7c8a841158751e4ddfe7391d138384e7f`（tree `8b7cfc60c510b81be020df1f6155647357833a09`；期间按 fetch/ff-only 同步了远端最新两个 HTA-B-18 提交）。初始工作区干净。
- 继承原审计基线 `c429d26454ea21da15fa17910cb18d648de5ee0c` 的 456 条生产覆盖台账与 131 条非生产记录；保留原三份材料不覆盖。本轮差异审核：a768da77 HTA-B-11 移除系统 BACK 事务 fallback 并要求实时物理返回目标；fe79b724/F70 将 BIR 材料迁入当前目录；ed2f87c3/e1bc4ed7 实施 HTA-B-18 物理关闭控件绑定及语义 dismiss 退役，并迁移对应断言。当前返回/关闭事务均须描述为真实物理控件与统一 GestureApi，不得描述为系统 BACK 或语义 dismiss。
- 全部 9 个模块依赖方向、`AGENTS.md`、规则分片 00–15、架构/治理/业务回归政策和治理四件套已阅读；相关 HTA 施工/检查点及 B-11 实际实现结果纳入差异证据。未执行生产构建/测试/CI/真机；这些不是审计通过的替代条件。
- 原台账总量继承：生产 456 文件、非生产 131 记录；类目原数量 39 GREETINGS_ONLY、17 MIXED、5 COMPOSITION、53 SHARED_TRANSACTION、23 UNRESOLVED、292 SHARED_CAPABILITY、27 OTHER_BUSINESS。R1 override 文件将 23 个 UNRESOLVED 全部裁决，重分类四个私聊专属文件及四个原 GREETINGS_ONLY 的跨业务对象。增量分类总数为 GREETINGS_ONLY 35、MIXED 20、COMPOSITION 6、SHARED_TRANSACTION 57、SHARED_CAPABILITY 303、GLOBAL_GOVERNANCE 4、PRIVATE_ONLY 4、OTHER_BUSINESS 27、UNRESOLVED 0，合计 456；其他未涉对象继承原文件级标签，不代表全仓语义调用图完整。

## 2. 执行覆盖和限制

R1-01：23/23 个旧 UNRESOLVED 有逐行裁决见 `BIR-01-R1-CLASSIFICATION-OVERRIDES.tsv`；PrivateMessages controller/executor/policy/checkpoint 标为 PRIVATE_ONLY。
R1-02：53 个原 shared transaction 候选逐一裁决，并将 2 个原标 GREETINGS_ONLY 的共享事务追加，合计 55 行 编入 `BIR-01-SHARED-TRANSACTION-OWNERSHIP.tsv`，链接原行源证据和当前权威持有者；关键共享事务的消费者由符号级 bounded `rg` 反向引用补充，原对象 SHA 与当前 blob 比对写在 ledger；完整编译引用图仍 NOT_RUN，另见 dependency map。私聊 4 项从共享事务改为 PRIVATE_ONLY。
R1-03：导航/返回、资料身份、身份缓存、gesture 写授权及 B-11 改动列入目标架构、依赖/验收矩阵。资料返回坚持 fresh window + 当前物理控件 + GestureApi + 新页面验证；旧系统 BACK 路径不再存在。HTA-B-18 又把弹窗安全关闭绑定到精确待派发命令、当前窗口和真实关闭控件，退役不能恢复 ACTION_DISMISS/node action。设备实证 NOT_RUN。
R1-04：17 mixed + 5 composition，加上 4 个旧标 GREETINGS_ONLY 但经反向消费者验证的混合/共享对象，共 26 个对象列符号级拆分建议；Runtime、Adapter、Port、Ownership、Read/Draft coordinator 的具体业务职责和原位置处置见 `BIR-01-MIXED-SYMBOL-DISPOSITION.tsv`。对散布 Runtime 的所有逐 field 编译引用尚需施工前 IDE/编译核验。
R1-05：正向/反向依赖清单包括构造注入、task ID/route/policy、lease/authorization、checkpoint/recovery、send journal、Momo adapter、OCR/read, CI/source export、historical diagnostics；原 53 项各自 cross-link ownership ledger，另有新增消费者候选。没有以无关键词命中证明不存在依赖。
R1-06/07：目标目录与单一共享事务 owner 冻结于 `BIR-01-TARGET-ARCHITECTURE.md`；共享实现不复制。迁移旧路径、成员退役和业务最终退役分开列明。
R1-08：20 个业务集成点、在途任务和兼容职责见 integration manifest。
R1-09：131 条非生产记录的逐 ID crosswalk 已生成；BIR-NP-091/092 根据对应 TSV 源文件逐条重建错位片段（NP-092 316 条源行），详见 `BIR-01-NP-091-092-SOURCE-ROW-REPAIR.tsv`，不改变原记录。迁移等价/负向保护见 acceptance matrix。
R1-10：临时 worktree 的物理删除实验设计已给出；本次没有创建 worktree 或删除源码。

## 3. 分类纠正与共享事务裁决

- BIR-PROD-279 `PrivateMessagesTaskController.kt`、280 `PrivateMessagesTaskExecutor.kt`、321 `PrivateMessagesPolicy.kt`、332 `PrivateMessagesTraversalCheckpointRepository.kt` 应为 PRIVATE_ONLY。它们定义私聊 task id、私聊 session traversal、private unread/history policy、private cursor/checkpoint；招呼有各自 ReceivedGreetings task/controller/journal 契约。完整分类复核结果见上：原 53 项中 4 个私聊专属；加原未决 6 个共享事务和 2 个由反向消费者发现的旧 greeting-only 共享事务后，共 57 个 SHARED_TRANSACTION。此分类只表达边界，不是删除建议。
- 共享事务必须继续唯一实现：Momo profile identity result/parser，ContactIdentityManager，message read/OCR，AI draft/send receipt，task ownership/lease，popup safe inspection，navigation transaction，unified recovery，shared message/session models。
- 原 GREETINGS_ONLY 名称也有误导：`MomoSayHiListReturnConfirmationPolicy` 被 private `MomoCompletionBackRetryGate` 与 image `navigationSourceProof` 使用；identity parser 用于 private profile；`normalizeIdentityDisplayName` 用于 private draft；`MomoSayHiProfileParser.parseDistanceToken` 被通用 conversation-filter parser 使用。四项原标 GREETINGS_ONLY 的对象已补入 mixed/shared override 与符号清单。目标是共享成员改名/归位，保留不同 transaction instances，而非删除或合并其状态。
- `ChatSessionManagementPolicy.greetingSearchBoundaryEvidence` 为实质混合成员；只移出 greet discovery evidence，保留 generic session/return 安全契约及 system-row 不可点击边界。Popup 的 greeting-card 分支是 shared inspector 的平台事实；B-18 新增真实关闭控件/当前命令/窗口安全边界，退役设计必须保留该物理关闭通道和 Critical overlay safety，只能去除 greeting card 识别分支。

## 4. 正反向调用和退役闭环

入口链为：AppCompositionRoot 显式组装 → RunSession task/mode route → Runtime 交接及 flow → lease/task ownership → page observer/recognizer → MomoSocialAdapter 与组件 → message read/OCR → AI/draft/send transaction → durable receipt → physical destination proof → traversal return receipt/checkpoint → private lease/cursor resume。逆向链接覆盖 consumer、data store、recovery registration、diagnostic/archive、test/architecture guard 和 source export workflow。具体依赖编号在 `BIR-01-DEPENDENCY-MAPPING.tsv`。

业务退役顺序不是先删目录：停止新 admission → 等待/只读核实在途发送，阻断/失效 generation/lease/watchers/callbacks → 解绑 route/policy/task/recovery/write scope → 停止 greeting 专属 store 的新写 → 移除 greeting-only 源文件/符号与同批旧路径 → 更新 tests, guards, workflow → 保留 historical reader/export 和未裁决的持久数据 → 在隔离 worktree 验证。不得把配置关闭视为退役。

## 5. BIR-NP-091/092 数据纠正

原非生产 TSV 的 NP-091 将 milestone 源行从列 5 溢出到 8；NP-092 把 ownership ledger schema 注释和多条 source rows 错当单条记录。`BIR-01-NONPROD-CROSSWALK.tsv` 保留稳定 ID 并指出原 source blob/对应真实行；NP-091 以 34、65、70、71 等真实行映射 identity/OCR/greeting contracts，NP-092 以 schema 行 4–5 与实际记录行 77–392 逐行映射，原十列字段在修复表中保留；原始空末列以 `<EMPTY_FIELD>` 显式填充，避免 TSV 末尾 tab 造成字段错位。未更改原始文件，也未把列错位内容解释成已执行测试。其余 129 行沿用原 ID、路径、分类/测试状态；需要注意原始台账是路径/合同索引，不代表这些文件都已逐行重新阅读全文。

## 6. 目标目录及执行阶段

依赖关系：P0 → P1 → P2 → (P3, P4) → P5 → P6 → P7。P3/P4 可并行审计但不能并行改同一 Adapter/Runtime；在一个 stage 内按下列 batch atomic closeout，旧替代符号同批退出。

- **P0 审计冻结**：输出本报告及 TSV，锁定 production base and unresolved decisions。无生产 diff。
- **P1 共享 Momo 子事务归位**：BIR-S01；`MomoSayHiListReturnConfirmationPolicy`→通用 Momo return-stability helper；`MomoSayHiPlatformIdentityParser`→共享 identity parser；拆出 `normalizeIdentityDisplayName` 和距离 parser；保持所有消费者及算法结果。旧 helper/import 同提交删除。门禁：private/greet/image profile+return tests。
- **P2 共享业务事务归属**：BIR-S02；AiReply shared read/OCR/draft/receipt/ownership/recovery/navigation, popup and session management; preserve single owners; move only the greeting-only session boundary/popup classification to greet platform/behavior owner. Contract changes require separate approval. Include cutover and old branch removal in each transaction batch. Gates: no replay, lease/generation, wrong-window, popup critical overlay.
- **P3 招呼业务/适配/数据物理分组**：BIR-S03; move business `ReceivedGreetings*`, policy, ports/journal and Momo SayHi-only classes/data stores to specified directories; rewire adapters/tests/source export in same commit, remove old paths same commit. Keep serialization keys and compatibility. Gates: golden closure, Momo tests, data restore/failure.
- **P4 混合 Runtime/Adapter/Port/Composition 切分**：BIR-S04; exact symbols in mixed ledger; remove old branch same batch, no whole-file move. Preserve private logic and owner. Gate compile every `ChatPagePort` implementor and all private+greet flows, no default-success.
- **P5 Lifecycle, integration, recovery and data compatibility**: BIR-S05; detach callbacks/routes/task identity/write scope/recovery schedule after drain; settle legacy store/archive retention; no new scheduler/lease. Retire old wiring same batch. Gates restart, stale callback, unknown send, duplicate receipt and ownership.
- **P6 Contracts/architecture/tests/export**: BIR-S06; update business capability, architecture guards, source export, golden suite only under explicit product-level authorization; retain unrelated failure boundaries. Old references and tests are retired/rewritten atomically only after independent guard proof.
- **P7 Temporary isolation removal experiment**: BIR-S07; exact PP-DEV SHA worktree, physically remove approved greeting assets and wiring, build modules/two APKs, run private+browse+shared regressions and negative stale-route tests; no cherry-pick or commit to PP-DEV. Reconcile data policy and report device NOT_RUN if no device.

Each future batch record must include exact object IDs and symbol list from TSV, dependencies, prohibited scope, preserved behavior, target owner, wiring change, old-symbol removal, test/negative inject, plus rollback boundary. No stage may start while its required data/API decisions block the affected changes; independent authorized mappings can continue.

## 7. 按施工批次执行的准确范围

每个批次只在后续获得代码施工授权后执行；下列范围以稳定 BIR-PROD ID 和符号表为准，原路径退役须与切换同批完成。

- **BIR-S01 / P1**：共享 Momo helper 归位。文件：`MomoSayHiListReturnConfirmationPolicy.kt`、`MomoCompletionBackRetryGate.kt`、`MomoImageSendTransactionController.kt`、`MomoSocialAdapter.kt`、`MomoReceivedGreetingsEntrySearchController.kt`、`MomoSayHiPlatformIdentityParser.kt`、`MomoSocialAdapterComponents.kt`、`MomoSayHiIdentityFingerprintPolicy.kt`、`MomoDraftTransactionController.kt`、`MomoSayHiProfile.kt`、`MomoConversationFilterEvidenceParser.kt`。仅改 `normalizeIdentityDisplayName`、`parseDistanceToken`、共享 stable-window policy/parser 命名与调用；不改逻辑输出/时限/样本状态；旧 import 同批清除。前置：冻结输入输出样本。验收：私聊档案、招呼档案、图片源证据、独立返回实例正负用例。
- **BIR-S02 / P2**：共享事务接口裁决与必要的 greeting 成员迁出。精确对象由共享事务 TSV 中 257–278、292–316、319–336 以及未决覆盖 084/093/259/262/264/269/273/275/306/308/328 标识；实际实现文件以 path 列为准。只允许把业务规则回到已有业务 owner，保留 single-owner 的 AI draft/read/identity/navigation/recovery/popup 安全事务；不新增 coordinator、lease 或接口默认成功。每个剪除分支同批删旧调用；门禁为任务交接、重复收据、unknown send 不重播、stale window/generation、popup 安全负例。
- **BIR-S03 / P3**：招呼独有文件物理分组。按 LEGACY 表中 GREETINGS_ONLY 源文件列表，业务 `ReceivedGreetings*`/`MomoReceivedGreetings*`、`ReceivedGreetingsPolicy`、journal/checkpoint port 移入 architecture 指定 business 子路径；Momo `MomoSayHi*`/`MomoReceivedGreetings*` 移入 app adapter 子路径；两 data store 移入 app data 子路径。`AppCompositionRoot`、tests、source export 同批接线，老路径零引用即退役。保持持久化 key/编码和现有接口结果，不改 private/browse。验收 greeting golden、序列化/恢复/写失败与 source-export guard。
- **BIR-S04 / P4**：符号级混合拆分。主要源：`AiReplyObservationRuntime.kt`（start/handoff/return/quota/read/OCR/draft/recovery callbacks）、`MomoSocialAdapter.kt`（entry/list/profile/avatar/detail/return）、`MomoSocialAdapterComponents.kt`（ProfileCapture per-visit state）、`ChatPagePort.kt`（`ReceivedGreetings*` API）、`AiReplyDraftCoordinator.kt`（Greeting source/no-send/defer/history branches）、`AiReplyTaskOwnership.kt`（paired quota/handoff）、`ChatMessageReadCoordinator.kt`（greeting retry lane）以及 20 个混合/装配成员。按 MIXED 表逐符号改写，旧分支/字段/API 与替换接线同批，不搬整个大文件；必须编译所有实现与 fixture，不更改 private branch 或 default behavior。
- **BIR-S05 / P5**：接入、状态、恢复及数据兼容。根据 Integration Manifest INT-01–20 依次停新入口、排空或失效任务 lease/callback/retry、解除 route/policy/watcher/checkpoint/write-scope，再停止 greeting store 新写；只能在 unknown send read-only reconciliation 后处理旧数据。替代旧 registration/store writer 同批移除；TaskCoordinator、RecoveryScheduler、历史 reader/export 留存。验收 restart/late callback/duplicate receipt/persistence failure。
- **BIR-S06 / P6**：工程合同。仅产品授权后更新 `verify_business_results.py`、`business_capability_evidence.json`、`pp_r00_freeze.json`/`pp_r01_contracts.json` 的 active requirement（历史 freeze 不改事实）、相关 tests 和 `.github/workflows/export-pp-source-txt.yml` 路径。旧 greeting-only assertions 可退役，但 unrelated/private/browse safety boundaries 不得减少；先正例再做退化注入。
- **BIR-S07 / P7**：单独临时 worktree 物理隔离实验；不提交实验删除到 PP-DEV。文件/接入范围按 P3–P6 清单。先运行基线，再完整移除 greeting-only files/routes/active handlers, 构建 app/plugins 并跑私聊、浏览和 shared transaction tests；扫描不存在活动 route/task/callback/recovery/write path；留存兼容数据不清除。实验不通过则 BLOCKED，不将 feature flag 当成隔离证明。

禁止范围：新增 Gradle module/architecture layer/parallel state owner；改变安全断言、指纹、手势、默认配置、租约、发送重试/未知结果策略、已有持久化格式；整文件搬移 Runtime/Adapter/Port；本审计阶段实际执行上列任何生产改动。

## 8. Behavior-equivalence and validation

`BIR-01-ACCEPTANCE-MATRIX.tsv` maps private/greetings/browse golden closure, identity/profile, message read/OCR, task handoff, draft/send receipt, no resend, navigation target, recovery, data persistence, write authorization, popup safety, architecture detection and historical archive behavior. All are SOURCE_CONTRACT_ONLY / DESIGN_ONLY until executed. Required future implementation tests include existing `ReceivedGreetingsGoldenClosureTest`, `PrivateMessagesGoldenClosureTest`, `BrowseGoldenClosureTest`, `MomoReceivedGreetingsProtectionTest`, identity/profile, page observation, recovery, authorization, gesture, reply draft and persistence suites, plus architecture checks. 本轮未运行测试/构建/CI/设备；HTA-B-18 的前一 run 47765831046 失败于旧架构断言，e1bc4ed7 是断言迁移修复后的 HEAD，checkpoint 标记新 run CI_PENDING。

## 9. Scope exclusions and known limits

No production/test/config/manifest/AIDL/Gradle edits; no business deletion; no runtime test, build, CI, worktree experiment, device test, compiler-generated call graph or external-client test. Third-party internals and generated artifacts excluded; project-side contracts remain scoped. No evidence authorizes deletion of persisted greeting records or archived diagnostic events.

## 10. Artifact consistency self-check target

Final document-only audit must verify TSV headers, stable ID uniqueness, 23 original unresolved dispositions, 55 shared-ledger rows (53 original candidates plus 2 reverse-discovered shared transactions), 26 mixed/composition objects, 131 NP IDs, and 320 repaired NP-091/092 source fragments, and all links point to active files. Production path diff must be empty; only the 11 new audit deliverables listed in this report may be committed; preserve the original task specification and three source materials.

## 11. 最小阻塞裁决

1. **Data owner**：对 traversal checkpoint、send/return journal 与 greeting diagnostic history，确定保留期限/迁移/清除授权。影响 BIR-S03/S05/S07；无裁决默认保留数据与历史 reader，不做 purge。
2. **Contract owner**：确认 `ChatPagePort` greeting methods 是否只属仓内私有协议，是否允许收窄；影响 BIR-S04/S06。无裁决保持旧 API 并采用局部 adapter extraction。
3. **Product scope owner**：确认是否授权未来完整下线收到的招呼及移除其 golden closure requirement；本次无下线授权。影响 P5–P7。

## 12. 本轮交付文件

新增 11 个文件，原始任务规格、主报告和两份原始台账未覆盖：

1. `BIR-01-SHARED-TRANSACTION-OWNERSHIP.tsv`
2. `BIR-01-MIXED-SYMBOL-DISPOSITION.tsv`
3. `BIR-01-DEPENDENCY-MAPPING.tsv`
4. `BIR-01-TARGET-ARCHITECTURE.md`
5. `BIR-01-LEGACY-RETIREMENT.tsv`
6. `BIR-01-BUSINESS-INTEGRATION-MANIFEST.tsv`
7. `BIR-01-ACCEPTANCE-MATRIX.tsv`
8. `BIR-01-R1-CLASSIFICATION-OVERRIDES.tsv`
9. `BIR-01-NONPROD-CROSSWALK.tsv`
10. `BIR-01-NP-091-092-SOURCE-ROW-REPAIR.tsv`
11. 本汇总报告 `BIR-01-R1-SUPPLEMENTARY-AUDIT.md`

**最终状态：BLOCKED**（仅指实现规划仍需上述最小裁决和编译级依赖闭合；本次已授权的补充审计文档交付完成）。
