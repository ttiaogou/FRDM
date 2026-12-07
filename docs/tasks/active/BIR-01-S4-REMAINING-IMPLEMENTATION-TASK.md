# BIR-01｜收到的招呼物理独立化剩余正式施工任务书

状态：AUTHORIZED_FOR_S4_A_B / REVIEW_REQUIRED_BEFORE_S5  
唯一授权仓库：ttiaogou/FRDM；唯一正式分支：PP-DEV。  
任务书编制基线：fe5706771457634e19075d60aff38867d561442f。原S4生产CI基线 fc68faaed96e75cd89a64e9b16485a360168b94e（Freedom CI 47843634957）；原S5删除实验 FAIL。本任务不是重做S1–S4，也不修改原审计事实。

## 1. 目标、执行权限与唯一流程

目标：在不改变现有招呼、私聊、浏览实际行为的前提下，将收到的招呼专属事务（G）集中于既有三个分层专属目录；公共事务（S）维持唯一原权威；私聊（P）和浏览（B）不得反向依赖G具体实现；配对交接（I）可断接。最终只有删除G专属目录及有限、明确登记的外部调用/注册/测试工程接入点，即可干净退出G；无须修改公共算法或其他业务实现。

本次启动 Codex 只执行 **S4-A → S4-B**，完成阶段提交、全部适用CI、根因修复及证据交付后结束本次施工。阶段间不需要人工确认。随后由Chat进行基于实际施工SHA的复审（原最终验收环节，不增加审计阶段），解决实际残余职责与测试裁决；只有得到明确S5准入及批准白名单，再启动Codex执行S5。禁止本次自动进入删除模拟。

明确分工：
- Codex：按现有职责裁决实际迁移、切流、旧位退役、机械参数/类型/可见性/调用改接，运行原测试与CI并修根因；实际代码中发现遗漏引用，按已裁决owner改接，不为等待事前完整调用图停工。
- Chat：施工后根据真实SHA复核未决职责、调用闭包、728候选测试及历史数据；给出最终S5批准清单。Codex不得自行改变职责、发明公共机制、放宽门禁或把无法裁决的职责当作普通编译错误。
- 真正不可裁决的冲突：保留原安全行为，记录文件/符号/实际调用/冲突合同/最小证据和已执行命令；继续不依赖该问题的授权施工。不得推送不可编译或门禁失败的中间状态。如果阻塞使完整阶段无法交付，提交仅在已形成独立、完整且通过门禁的授权批次时允许，并报告 BLOCKED，不能称阶段完成或进入下一阶段。禁止以一般“需要再审计”作为停工理由。

## 2. 启动与边界（立即执行）

确认本地仓库、origin、PP-DEV、干净工作区，fetch并仅fast-forward，记录实际HEAD。核对编制基线到实际HEAD的差异；若有非文档变更，只重定位本任务受影响锚点，冲突不得覆盖并发工作。读取 AGENTS.md、00必读和本任务触及的规则分片、架构治理四件套及其政策。按原规范维护本任务直接相关记录，不修改AGENTS.md及规则分片。

不得改变九Gradle模块/依赖方向、页面指纹结构、手势算法/参数/时序、无障碍唯一入口、默认配置、业务行为、持久化schema、统一观测/导出入口、安全断言。保留B-10/B-29保护；不新建协调器/管理器/状态机/锁/租约/计数/调度器/OCR flight/手势入口/归档入口，不留长期兼容alias、默认成功或空实现。只允许同批退役本任务已裁决且实际被替代的旧实现和旧路径；不删除其他文件、测试或有效断言，不顺手施工私聊独立化、观测系统独立化、HTA其他事项。新增文件仅限批准的落点/必要窄合同及交付记录，登记路径原因。

## 3. 施工依据与冲突处理（读现有成果，不重复审计）

以下文件均位于本目录。按表直接使用明确映射，不要求重新全仓审计或复制大型台账。

| 文件 | 直接执行用途 |
|---|---|
| [R2-08原施工书](BIR-01-R2-08-IMPLEMENTATION-TASK.md) | 原行为合同、目标目录、工程命令、S1–S4历史记录、最终验收 |
| [S4-R1职责裁决](BIR-01-S4-R1-RESPONSIBILITY-DISPOSITION.md) | 36个Runtime、17个平台混合主干的职责裁决及新增反向依赖 |
| [S4-R2迁移退役映射](BIR-01-S4-R2-MIGRATION-RETIREMENT-MAP.md) | 53混合主干、17切线、82特殊成员、28宿主引用、20接入类别 |
| [S4-R3反证与施工映射](BIR-01-S4-R3-COUNTERPROOF-IMPLEMENTATION-TASK.md) | CE-01–12、三目录44文件候选、§5 S4-A、§6 D01–D17 |
| [R3-01调用闭包](BIR-01-S4-R3-01-CALL-CLOSURE.md) | §1纠偏、§2窄操作、§3捕获合同、§4 B01–17、§5原82项、§6–9 X区段及W叶级接线 |
| [R3-02测试工程合同](BIR-01-S4-R3-02-TEST-ENGINEERING-DISCONNECT.md) | 正式施工只retarget、45测试/11工程规则、混合断言及S5产品范围边界 |
| [测试明细](BIR-01-S4-R3-02-TEST-DISPOSITION.tsv) / [工程明细](BIR-01-S4-R3-02-ENGINEERING-DISPOSITION.tsv) | 实际测试/夹具/规则定位；非自动删段清单 |
| [R3-03修订报告](BIR-01-S4-R3-03-FINAL-RETIREMENT-ADMISSION.md) | 新准入裁决、1059项互斥证据分组、未核销项与历史兼容 |
| [原退役台账](BIR-01-LEGACY-RETIREMENT.tsv) / [专属目标](BIR-01-R2-07-EXCLUSIVE-TARGETS.tsv) | 原ID、迁移目标与退役条件；30项路径已迁，不重做 |
| [接入台账](BIR-01-BUSINESS-INTEGRATION-MANIFEST.tsv) / [验收矩阵](BIR-01-ACCEPTANCE-MATRIX.tsv) | INT-01–20与ACC-01–14；施工证据和后续验收 |
| BIR-01-R2-07-FIXTURE-REFERENCES.tsv / BIR-01-R2-07-ENGINEERING-REFERENCES.tsv | 原引用索引；优先采用R3-02当前锚点 |

冲突优先级：现行强制规范及冻结行为、安全合同 > 本书与修订R3-03的执行授权/顺序 > R3-01对R2/R3旧行号及参数的具体纠偏、R3-02测试精确合同 > R3/R2/R1早期索引 > 原R2-08历史计划。源码实际签名决定机械接线，不能用新事实自行改变已裁决职责。旧文档的 NOT_IMPLEMENTATION_READY 和直接进入S5属于历史流程裁决，已被修订，不代表技术证据PASS。

## 4. S4-A 混合宿主职责迁移（正式分支一次原子施工）

按R3 §5和R3-01 §1–9具体映射施工。以下为必须全部覆盖的工作包，不拆成新审计阶段；可在同一批本地按依赖顺序多次编译。

| 工作包 | 实际施工及旧位退出 | 必须保留 |
|---|---|---|
| A1 Runtime组合 | 现有 R/F/V 的G port、repo、7回调从C接入；R3-01的单一中性不透明registration，G factory内部构造原F/V/watcher；解决internal/public可见性；R去强制cast/具体实例依赖及被替换字段 | 单一lease、scheduler、watcher原350L/8与恢复权威；未注册不创建G、旧回调不落P |
| A2 G完整事务 | 原R:896–953、965–1055、1062–1268、10950–10965等迁F/V；82特殊成员按R3-01 §5逐项改接；0453按CE-12处理 | 原1273/1304 P方法留原owner；原binding/visit/lease/run、atomic once、同步/异步返回、失败处理；先journal→sample→BACK→双样本 |
| A3 混合控制流 | 53主干、B01–17/X01–09按R2、R3-01逐切线；实际live-in/live-out通过窄参数、原回调和真实编译修正；迁移原G分支、退役旧体；禁止整搬1917–3523、6867–7789 | 共同read/OCR/send/recovery/trace、P分支与11331–11342取消顺序；原fresh source、captured binding、stale callback、send UNKNOWN只读 |
| A4 配对 | CE-07/08：P terminal return与reconcile留P，I仅配额/交接；8739–8742为G接入；7965先原veto再P记录；共享yield enum归shared/task并退役旧定义 | P历史任务、检查点、quota证据、原枚举值；G absent无pair wake、无假回执 |
| A5 平台宿主 | R3-01 §8–9：W不再持完整A；28 host成员和叶级对象/别名按原窄操作接入；共同fingerprint归shared/page，navigation diagnostic归原共同owner；A只消费中性事实，G专属repo/workflow由C组合；退役原位专属字段/直接访问 | 同一root/window/GestureApi、profile lock、identity、diagnostics、sample store；B-29原card/lease/request/window、Activity边界，不复制共享事务 |
| A6 机械改接 | 同批更新所有受影响生产、测试、工程路径/构造；用实际编译结果闭合引用；维护1059原ID实际处置记录 | 原测试、断言、阈值、fixture同步/异步语义不变；不为编译加入无效实现 |

主要路径按R3-01固定blob重新定位；R=AiReplyObservationRuntime.kt，F=ReceivedGreetingsTaskFlowController.kt，I=AiReplyTaskOwnership.kt，A=MomoSocialAdapter.kt，W=MomoReceivedGreetingsWorkflow.kt，C=AppCompositionRoot.kt，V=ReceivedGreetingsCheckpointVerification.kt。

A批完成标准：以上迁移/切流/旧位退役同批完成；实际diff及原owner证明、旧符号引用扫描、全部正式门禁和CI通过。可为本阶段编译而同批完成B的最小必要接线，须登记实际完成项，B不重做。按§6原子提交及CI后连续进入S4-B。

## 5. S4-B 外部接入、旧位退役与正式交付

逐项实施R3 §6 D01–D17 与R2 §6 INT-01–20，按实际A批代码重定位。所有G活动职责归G或明确可断接的组合入口；不能迁到其他公共文件隐藏。正式仍注册并运行G。执行重点：

| 工作包 | 必须完成 |
|---|---|
| B1 注册及生命周期 | D01–08：route、mode、allowlist、port/repo、7回调、source provider、policy、recovery/owner注册按原合同切流；G未注册时无任务/定时器/wake/恢复/写权限；旧G不得默认P |
| B2 平台事实及观测 | D09–11、D14、D16：G matcher、profile provider、recorder/run hook及active producer独立注册；保留真实第三方页共享只读识别、误写拒绝、共同archive/monitor、旧ZIP及历史字段；不清空存储 |
| B3 最终写权和发送 | D12–13：保留正式G合法权限及原共同安全gate；使活动许可/发送路由可精确断接；旧taskId/scope无注册时不能写；原draft/receipt/journal锁、历史source/hash、UNKNOWN只读保持。R3-03 §3中shared draft列出的活动分支逐点改接或登记其保留理由 |
| B4 配置/工程入口 | D15/17：保留注释与历史事实，核对实际配置消费者；正式source-export仅retarget已迁文件；无注册后无G活动入口；不改workflow触发或默认配置 |
| B5 正式测试 | R3-02：全部现有有效测试与断言保留，仅按实际owner/构造/路径改接。测试文件名不是职责归属；两G命名文件共同保护不删。保持3黄金、13能力及原共同负例；728候选不做提前删除判定。按原测试入口补缺失的未注册G、旧回调拒绝/P独立运行、无重复owner等必要保护，优先既有文件 |
| B6 实际退役证据 | 原1059 ID逐项追加实际状态与证据，20类外部接入及实际G外部引用逐项记录；原30仅核销，历史43不重复搬；现有450保留主干不得机械删；454证据不足不等于改454处。区分已完成、保留、未证明；不以同名/编译通过替代职责核销 |

历史兼容冻结：momo_received_greetings_traversal、momo_greetings_send_return_journal 两个SharedPreferences及历史hash、旧诊断标签、归档schema不修改/清空；正式保留原读写语义。未决发送只能按原只读核验，禁止重放或跨P归属。S5的历史独立读取、归档读回、未决事务退役策略由Chat在施工后按真实实现裁决；现阶段如发现实际冲突原样记录，不新增迁移方案。

B批最终交付：完成已明确的全部施工和适用门禁；真实调用闭包、测试跨文件fixture与历史兼容未证明之处按实际证据报告，不把“待Chat复审”当作实际退役通过。完成§6与§7后结束本次Codex施工，不执行S5。

## 6. 每阶段实际验证与提交（A、B各自完整执行）

在实际可构建环境复用现有JDK/Android SDK/Gradle及仓库原入口；无环境须明确实际缺项，不提交工具链/Wrapper或改CI来绕过。以 .github/workflows/android-build.yml 当前有效配置及原R2-08 §6为准，执行全部适用命令，原参数和报告输入保持：

- 编译：Gradle :business:compileKotlin :app:compileDebugKotlin。
- 架构：python3 -m unittest discover -s tools/architecture -p 'test_*.py' -v；python3 tools/architecture/verify_boundaries.py --root . --show-advisories；原XML检查。
- 六模块真实回归：:business:test :core:test :gesture-core:test :gesture-runtime:test :app:testDebugUnitTest :ocr-plugin:testDebugUnitTest，按原CI参数，随后执行 verify_gesture_behavior_results.py、verify_business_results.py；三黄金及13能力必须真实执行，未执行/skip不计PASS。
- 双APK：:app:assembleDebug :ocr-plugin:assembleDebug；现有签名/产物合同不改。
- 原行为负例与定向退化：保留旧租约/代次、重复收据、未确认发送、错误目标、未注册G、共享状态唯一及P/B原保护；退化注入仅本地临时进行并还原，记录真实拒绝。
- 检查git diff --check、完整diff、直接相关文件、无未授权变更；检查工作区干净；阶段整批提交并推送PP-DEV。不得按文件碎片提交、强推或覆盖并发修改。
- 查询该准确head_sha对应Freedom CI，全部适用job成功才能进入下一阶段。CodeQL/publish按现行workflow条件SKIPPED如实报告；不得为绿色修改触发条件。失败先读日志修根因、复验；如已推送失败提交，仅同阶段整批纠正提交，记录原因。不得盲重跑或改断言换通过。

正式阶段不以CI通过声称真机通过。没有设备则NOT_RUN。CI外部阻塞/环境失败必须给实际日志和状态，不能标绿。

## 7. S4-B完成后提交给Chat的实际证据（唯一交接）

沿用原台账与本书下方执行记录；不为每次运行创建新文档。允许一个集中迁后明细TSV（同目录 BIR-01-S4-POST-CONSTRUCTION-EVIDENCE.tsv，新增原因：一次性交付实际逐项核销及S5候选清单；若用原台账追加列即可完整表达则不重复建表）。

交付至少包括：
1. A/B各自准确SHA、CI run链接及job终态、完整diff或可复查Git差异、实际命令/退出码、三黄金实际suite/class/case、双APK、未运行项。
2. 原1059个ID一一可追溯：原path/symbol、当前path/symbol、实际处置 MOVED_RETIRED / KEEP_SHARED / KEEP_HISTORY / INTEGRATION_ONLY / BLOCKED、当前证据锚、剩余消费者及测试依据；不丢行、不将450/454按组机械认定。
3. 三个G目录实际文件清单（原15/27/2仅为旧基线，新增迁移文件一并登记）；剩余外部接入候选：实际S4-B SHA、path/symbol、准确代码块或配置项、断接动作、保留理由、涉及测试/工程条款。D01–17与INT-01–20交叉映射；直接和间接调用的实际证据，未证明项单列。
4. 45测试/11工程规则迁后引用与真实suite/class报告；728候选中实际发生变化的路径/方法、夹具消费者、共同断言、未决原因；不得自动批准纯G或整文件删除。历史schema/读取/未决义务保留事实与未证实项。
5. 确实有职责冲突则给最小可复现调用链及涉及的原裁决编号；不让Chat重新猜全仓。不需要为不受影响的已完成项重复审计。

交接状态仅使用 S4_AB_COMPLETED_PENDING_CHAT_REVIEW 或 S4_AB_BLOCKED_WITH_EVIDENCE。前者不是S5_PASS或最终物理独立验收。Chat须基于真实施工SHA给出S5_ADMITTED或S5_BLOCKED及精确处置。未获准不得执行下一节。

## 8. S5 隔离删除模拟（仅在Chat批准后另行启动Codex）

目标：最终实际证明“删目录 + 删有限接入点”成立，不重做业务。以Chat批准且全部适用CI通过的准确SHA建立干净临时worktree；记录HEAD，不推送临时副本，不在正式PP-DEV删功能。最终目录边界：

- business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/
- app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/
- app/src/main/java/com/freedom/data/social/momo/receivedgreetings/

仅按迁后批准白名单撤G活动注册/写许可/回调/任务与在途义务（旧租约/代次失效、旧发送仅只读隔离），再删三目录及批准的有限调用、测试/工程产品范围项。原R3-02七个场景仅候选，728项由复审精确裁决；共同测试及断言、P/B真实黄金及12剩余能力、原失败/缺失/跳过/重复/alias拒绝保持，原正式3黄金和13能力不变。不因外部真实G页仍存在而放宽识别和误写防御。保留批准的历史标签、存量文件、原schema、归档读回；禁止新增replacement/no-op、改公共算法、修改其他业务、补写安全实现或降低断言使副本通过。

先执行 :business:compileKotlin，再执行全部适用架构、六模块真实测试、P/B黄金、双debug APK、Manifest/AIDL/IPC/资源/生成物及source-export相关检查、历史归档读回；执行删除后全仓反向扫描，区分允许的历史/只读事实和禁止的活动引用，确认无G任务、入口、lease、writer、timer、worker、callback、恢复、专属producer。记录真实删除diff、白名单、命令、退出码、完整编译诊断、报告、产物及原退化防护的实际拒绝。真机未执行单列NOT_RUN。

发现新增生产接缝遗漏：不得在隔离副本修改公共逻辑，回原S4-A/B职责位置完成修复、正式CI、定向Chat复审，再按新批准SHA重建临时副本。若隔离仍失败，报告 S5_FAIL/BLOCKED 及具体证据；只有实际全部适用门禁和ACC-12通过才允许 S5_PASS。最终正式分支只提交证据/核销记录，不提交模拟删除内容。原R2-08最终完成定义继续适用。

## 9. 执行记录（Codex按阶段追加，不覆盖历史）

| 阶段 | 实际基线/提交SHA | CI链接/结果 | 交付状态 |
|---|---|---|---|
| S4-A | `80c415ed410bda5137032d56ffee85fed0a2f61a` → `49fb4c393d4b4f93cd138db75368043dab848718` | [Freedom CI 47891815131](https://github.com/ttiaogou/FRDM/actions/runs/47891815131)：完成；适用构建/测试 job 成功，CodeQL/publish 按 workflow 条件跳过 | 已完成并通过；不重复施工 |
| S4-B | 基线 `49fb4c393d4b4f93cd138db75368043dab848718`；最终 SHA 以本记录所在提交为准 | 推送后查询该准确 SHA 的 Freedom CI；链接及终态随本次交接报告提供 | `S4_AB_BLOCKED_WITH_EVIDENCE`：施工及本地门禁完成；1022/1059 条仍明确标为 BLOCKED，交Chat复审，不视为已核销 |
| Chat施工复审 | S4-B 实际 SHA 见提交记录/交接 | 待Chat基于实际代码、CI和逐项证据复审 | 等待S4-B真实证据；S5未准入 |
| S5 | — | — | NOT_ADMITTED；原历史删除模拟FAIL |

### S4-A / S4-B 实际结果与边界

- S4-A 实际提交 `49fb4c393d4b4f93cd138db75368043dab848718`，已推送到唯一授权分支 PP-DEV。该SHA 的 Freedom CI run `47891815131` 全部适用 job 成功；CodeQL 与 publish 按 workflow 条件跳过。生产差异见 `git show 49fb4c393d4b4f93cd138db75368043dab848718`。该批次将 G 流程、平台宿主和状态所有权迁入既有 G owner /窄 host 合同，Runtime 净减少 1,049 行；没有新增独立调度器或状态机。
- S4-B 将七个 G 专属回调从 `AiReplyObservationRuntime` 构造字段及 `AppCompositionRoot` 的 Runtime 参数迁入可选 `AiReplyTaskIntegration`。生产工厂现在要求七个完整回调，删除默认闭包；App 根只向 G 注册传递原回调。未注册时 Runtime 不持有该对象、不会创建 G flow/verifier，也无回调、恢复或写入口。Runtime 中仍有的 `false` 拒绝分支只用于可选注册为空的 fail-closed 路径。原私聊回调与共享发送/租约/收据/日志语义不变。
- 七个回调旧字段与新 owner 对应：`deferGreetingSendForManualReturn`、`onGreetingDraftConversationObserved`、`verifyGreetingPreSendModelFailure`、`onGreetingModelFailureDeferred`、`greetingNoReplyCompleted`、`onVerifiedGreetingEntryRouteRecheck`、`onRecoveredGreetingSendTransaction`。旧 Runtime 字段已移除；当前唯一 G 注册在 `ReceivedGreetingsTaskIntegrationFactory` / `AiReplyTaskIntegration`，生产回调仍从 `AppCompositionRoot` 注入。测试专用 fail-closed 回调只存在于 `ReceivedGreetingsTaskIntegrationTestFactory`，不进入生产 API。
- D17：仅将本批迁移后的事务/host 源文件名加入 `.github/workflows/export-pp-source-txt.yml` 现有分类集合；未改 `PP` 分支触发条件、上传、门禁或导出合同。工作流只在 `PP` 分支运行，本次位于 PP-DEV，故该工作流未执行；不得声称导出产物已验证。
- D01–04、D06–16 保持已登记的 G route/mode/allowlist、页面与身份事实、策略、paired owner、权限、journal/checkpoint、诊断与 sample 接入。S4 保持招呼业务可运行，没有撤销正式 G 权限或清理历史存储。D05 回调接入与 D17 导出分类为本批实改；其他接入按原 R3-03/R3-01 接线记录继续作为 S5 候选，不因当前 CI 通过而核销。INT-01–20 继续遵循原 R2 §6 映射，不在本批删除。
- 新增 `BIR-01-S4-POST-CONSTRUCTION-EVIDENCE.tsv`：保留 1059 个唯一原ID及逐项状态，并附当前 G 生产目录文件清单（business 16、Momo adapter 30、data 2）。37 行 `MOVED_RETIRED`：30 行仅证明旧物理路径退出（明确不是全消费者/可删目录证明），7 行证明旧 Runtime callback 字段已退役并迁至 G integration。其余 1022 行均为 `BLOCKED`，当前 path/symbol、消费者或该行测试映射没有充分施工级闭合证据；未将原450/454分组或其他计划裁决冒充实证。
- S4-B 本地验证（各项成功）：`python3 -m unittest discover -s tools/architecture -p 'test_*.py'`（323 passed）；`python3 tools/architecture/verify_boundaries.py --root . --show-advisories`；`gradle :business:compileKotlin :business:compileTestKotlin :app:compileDebugKotlin`；六模块 `:business:test :core:test :gesture-core:test :gesture-runtime:test :app:testDebugUnitTest :ocr-plugin:testDebugUnitTest`（2644 tests，0 failures/errors/skips）；`verify_gesture_behavior_results.py`（25/25）；`verify_business_results.py`（290份报告、13组能力）；CI 同范围 Android XML 检查（14文件）；`:app:assembleDebug :ocr-plugin:assembleDebug`。三黄金实际 cases：收到招呼 9、私聊 49、浏览 38；均无失败/跳过。APK：app 6,876,347 bytes；OCR plugin 235,217,277 bytes。
- 首次架构测试因新增测试夹具未登记在 B02 测试源清单而失败；已按现有登记格式加入 `verify_boundaries.py` 的 B02 inventory，未改变检查规则。随后完整架构测试先 322 项通过；加入本批 source-export 检查后，最终全量架构测试 323 项通过。
- `docs/tasks/active/BIR-01-S4-POST-CONSTRUCTION-EVIDENCE.tsv` 的 1022 条 BLOCKED 是准确剩余证据缺口，不阻止把已授权代码批次交Chat复审，但禁止将本次状态写成完整物理退役或S5通过。当前仍有合法正式 G 生产接入，未执行 S5 删除模拟；真机测试 `NOT_RUN`。

本书仅授权既定施工，不授权扩张任务、重复审计或提前删除模拟。开始执行S4-A，完成并验证后连续S4-B，最终一次集中报告实际成果和阻塞。


## 10. Chat 施工复审：S5_BLOCKED（原S4定向纠正，不新增审计阶段）

复审源码基线：`b7a3255dcff146b83d70a9d139ba75671d4f551f`。原 S4-A SHA 49fb4c393d4b4f93cd138db75368043dab848718；S4-B 精确 SHA 的 [Freedom CI 47897863374](https://github.com/ttiaogou/FRDM/actions/runs/47897863374) 由授权接口确认 completed/success。与任务书编制提交 80c415ed410bda5137032d56ffee85fed0a2f61a 对比实际两次提交。正式构建/测试通过不代表去掉G后通过。逐项证据表37项为30路径+7回调旧字段证据，1022项为未建立逐条证据；不是1022个已确认代码故障。原S5 FAIL、本轮S5 NOT_RUN，真机NOT_RUN。以下为读取实际源码确认的阻断，非猜测编译日志。

| 纠正项（继承原编号） | 当前反证（b7a3255d） | 必须施工的已裁决边界 |
|---|---|---|
| CE-01/02/12、A1–A3、D08 | shared/task/AiReplyTaskIntegration.kt:6–9,15 直接import G；20–49字段/工厂仍携带G port/source/flow/verifier，52–88直接返回G具体实现。AiReplyObservationRuntime.kt:2–7,44–45,85,104–106直接import G；391/700具体可空类型；1957、2868–2931、3129–3169、8951–8982仍消费G专属类型与决定/分支。可空不等于编译时无依赖。 | 兑现原R3-01中性不透明注册与B01–17/X01–09迁移合同：G具体类型及专属decision控制流留G，shared registration仅持中性窄合同/行为回调；R按原共同处理结果分派，不接收G DTO、enum、port、verifier；原安全guard、原返回/时序保留。禁止把G类型移至shared冒充解耦。实际旧位与消费者同批核销。 |
| CE-03/06、A5、D09/10 | MomoSocialAdapter.kt:283直接实现G目录MomoReceivedGreetingsWorkflowHost；297–298无条件lazy构造W；348/351及499、578、925、1822等直接引用G设置、W状态和G嵌套类型。新窄Host是改善但公共A仍有反向依赖，删除G目录时接口及类型消失。 | 原W窄操作合同保留，G专属Host实现/组合由G侧装配，A不实现G目录接口、不创建G concrete；公共原操作/共享事实由中性接口或原有叶级操作供G调用。专属状态/判断迁回G；正式G仍按原时序、lease、card、profile安全运行；未注册时公共P不触发G实例。 |
| CE-04/05、A5 | A:348公共profileTransaction超时引用G settings；351公共profile source读W；1594–1612 inspectMomoNavigationEvidenceIfNeeded 的非G页面取证读取/写入W的lastMomoNavigationEvidenceAtMs、调用W recorder并读取G NAVIGATION_EVIDENCE_MAX_NODES。A:3253–3260身份头像请求仍引用G tap常量与G identity-child gate。 | 原已裁决共享平台事实、共同诊断/节流/重置归shared/page或原A/共同导航取证owner，G复用；共有profile/身份/导航参数按原实际值归共同settings（不改值、不复制常量、不迁移专属常量）；G特有avatar gate按真实owner留G并以原捕获lease/anchor事实接入，P路径保持原拒绝保护。不允许S5删除共享取证。 |
| D11、A5/B2 | MomoChatSessionSampleStore.kt:6/45 import并实现G目录sample/MomoReceivedGreetingsSampleStorePort；该接口:8–11是共同archive操作 registerRunScopedRecorder、withActiveRun、recordNodeTree。A:361也返回G port。 | 将共同archive操作合同置于现有shared/sample边界（中性名称，原三个签名保持），原Store唯一实现；G recorder只消费该合同。G producer注册可断接，历史schema及原store/monitor/runScope不变。不得删除共同store。 |
| D01–17/INT-01–20、B6 | 施工书§9明示D05、D17实改，其余接入候选未核销；AiReplyPolicyRegistry.kt:2/13仍为可辨认G policy注册，不应把全部公共依赖都包装成注册。 | 真正有限的composition/registry/route/权限注册允许保留为S5候选；对上述反证中的活动执行体和共享逆依赖先在正式S4纠正，不准列为S5删除公共算法。D12/13历史与活动路径原边界继续执行。 |

本次复审只依据实际读取的关键文件、Git差异、CI结果与交付证据；未建立编译器级全仓调用图，没有运行删除模拟，不声称已穷尽其余残留。728混合测试最终断接、历史数据读回及完整S5白名单尚未完成，不能批准S5。原45测试/11规则保留，正式三黄金和13能力保持。

**后续处置：按上表一次整批纠正原S4-A/B未落实的已裁决职责（不是新审计阶段）。** 复用已迁移成功的G事务及七回调，不重做S1–S3、不重做无关代码。执行本书§6全门禁和exact SHA CI；交付§7中实际受影响的逐符号证据及有限接入候选。1022记录不得机械改为PASS，也不要求逐项改代码；按实际职责与证据更新，证据不足如实记录。完成后Chat仅按纠正差异复核实际阻断、继续处理728候选及历史保留；S5仍需单独批准。当前不授权正式功能下线。


### Chat直接纠正施工记录（部分完成，非S4最终验收）

- 已提交第一批 `66cf48d6504bdf35f5a14f3021f1e4d13f4ee909`：公共归档接口迁至 shared/sample/MomoSampleStorePort，公共配置三项原值归共享 settings；原接口路径退役。用户手动启动 [Freedom CI 47900616084](https://github.com/ttiaogou/FRDM/actions/runs/47900616084)，已确认 head_sha 为该提交，查询时 queued。根据用户授权，本次继续施工，待CI后统一修复，不宣称通过。
- 本批实现 B01/B05：Runtime 原分类页/UNKNOWN 两段 decision 分派移入 ReceivedGreetingsTaskFlowController.handleActivePage/advanceUnknownPage；原两次 quota 检查、卡片READY条件、证明一次性消费、未知页防御、原外层返回和日志顺序保持；Runtime仅调用既有操作闭包。迁移保护断言指向新owner，保留原卡片条件。
- 原 GreetingReplySource 仅在 G factory 内构造；Runtime/shared integration 的两条回调边不再传G DTO，原绑定 rowKeyHash/contactId、原 lease/window/visit 检查及回调结果不变。其余具体G port/flow/verifier与binding/context等依赖尚未消除，不能宣称整个注册合同已中性化。
- CE-05：MomoSocialAdapter 重新成为共同导航取证唯一 scanner、节流时间、结构签名、record/reset owner。W通过既有窄Host复用，同一日志、标签、采样上限和reset时点不变。原只读外部页面标签文件迁至 shared/navigation/MomoNavigationEvidenceLabels，旧路径退役；原8项日志上限归共享settings；测试及source-export精确改接。G未注册后的共同生命周期reset仍需随平台接缝解耦验证。
- 尚未完成：CE-01/02/12 中除已迁分支外的Runtime/注册合同反向依赖，CE-03/06 平台Adapter与Workflow具体类型/构造/专属Host反向依赖，CE-04 共有页面事实及身份子事务接缝的完整闭合，D01–17/INT-01–20迁后精确白名单、728混合测试及1059项逐条实际核销、历史读取证明。禁止将本批代码当作这些任务的完成证据。
- 本批通过GitHub授权接口构造实际代码和差异；无完整本地构建环境，未执行编译、测试、APK或S5。必须在准确提交上跑原CI并据实际失败修根因；原测试、安全规则、默认参数、历史schema不降低。S5仍NOT_ADMITTED，真机NOT_RUN。

### Runtime/注册合同定向纠正（本次实际差异）

- 基线 `22502a45cb7042a122a29bb9aad2a8795b91af0e`。Runtime 与 shared/task/AiReplyTaskIntegration.kt 不再 import 或引用 G 专属包；注册返回 AiReplyTaskFlow / AiReplyTaskCheckpointVerification，中性启动/到达/访问证据和共同恢复阶段结果。原 G port、binding、arrival/back/status enum、checkpoint record/repository、恢复路由创建与实际验证器保留 G owner，未移动具体类型到 shared。共同访问证据不复制状态，异步 OCR 回调持原 binding 的复核闭包与基线发布闭包；原身份、visit/run、lease、发送确认及安全返回约束保留。
- B04/B06–14 等实际涉及详情到达、read admission、read batch、OCR、发送核验、draft/no-send/UNKNOWN 及返回分派迁入 G flow；共同调度、租约、配对交接及共同路由仍在 Runtime/原 owner。AiReplyTaskFlow 当前暴露的宿主调用仍较多，未证明 B01–17/X01–09 的全部混合分支退役，不能据直接包引用清零核销所有 CE-01/02/12 或认定 S5 可删。
- 精确迁移原断言引用，补充捕获证据不得跟随替换访问及中性检查点双快照测试；修正前一批 CI 47903702873 中 MomoPrivateFollowUpRecoveryTest 的三处旧 MomoReceivedGreetingsNavigationEvidencePolicy 引用。该 CI 架构与双 APK 通过，但单测编译失败，不能作全门禁通过依据。
- 本次仅施工 Runtime/注册合同及直接相关测试/规则；平台 Adapter/Workflow 生产代码不变，1059/728 不机械核销。授权接口提交前进行源码/差异一致性检查，无完整本地 Gradle/SDK 环境，本次构建、测试、APK 待 exact SHA CI；S5 NOT_ADMITTED、真机 NOT_RUN。


### 平台 Adapter/Workflow 与混合职责定向收尾（CI 待验）

- 基线 `e12d27c472b90bdc46062cbf2ff1f7acaaa79e1a`（Freedom CI 47909093799 success）。唯一授权分支 PP-DEV。Adapter 不再实现 G Host、不持有 G 专属 repository/Workflow 具体类型，也不构造 G；CompositionRoot 在既有装配处以 G factory 创建同一实例供中性平台 hooks 和 G pagePort 使用。未注册时 hooks 返回 null，不创建 G 实例。
- 原 Host 共同叶级操作归 shared/MomoAiPlatformOperations；G 专属存储、就绪判定和状态保留 G owner。卡片 READY 精确窗口、租约、命令证据和身份子访问 gate 由 W 提供；原公共最终窗口复核仍在 A。G 列表/资料滚动、入口位置记忆、手势 in-flight、生命周期和样本身份取值通过行为合同消费；A 独立保留真实列表页面识别、未注册拒绝进入私聊读取、公共导航取证重置、共享归档和公共身份操作。不改变历史 schema、共享常量值或时序参数。
- B03 手动返回的发送 hold 释放与行延期组合判断迁入 G flow；B10 发送确认记录持久化由 G flow 直接调用原 pagePort，撤销 Runtime 反向闭包和原未使用 return 闭包，保留落盘、样本、返回、证据复核次序。公共调度和共享样本存储仍由原 owner 提供。配对交接及剩余所有 B/X 逐项核销证据尚未建立。
- 更新原有架构断言指向迁移后真实 owner，保留原负例和安全约束；共享合同纳入既有 source-export。需在本批准确 SHA 上完成全部 CI。无完整本地 Android 构建环境，不声称已编译或真机通过；1059/728、D/INT 白名单、历史读取、S5 不在本批核销。S5 NOT_ADMITTED、真机 NOT_RUN。
