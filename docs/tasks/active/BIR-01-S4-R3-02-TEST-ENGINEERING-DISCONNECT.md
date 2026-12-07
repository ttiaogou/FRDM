# BIR-01 S4-R3-02｜测试与工程检测断接裁决

基线 PP-DEV 763f49e47d1301e51f59c8a2dbc5fbc564ea506d。本批只增加审计成果，未修改任何生产、测试、CI、规范或默认配置。继承 R2-08、S4-R1/R2/R3、R3-01、AGENTS.md、00、15 测试保护契约。仅针对原45测试/11工程规则，不增设审计阶段。正式分支招呼仍完整存在，S5 临时副本才模拟移除；禁止为通过测试减断言。

## 1. 证据和裁决代码

- BIR-01-S4-R3-02-TEST-DISPOSITION.tsv：45 个固定源码路径，2642 个 @Test 方法位置（包含手工补入 Unicode 方法名1个、完整 @org.junit.Test 2个），263 个相关辅助方法，121 个直接 import 记录（13个测试文件），32 个其余文件的文件级记录。方法位置、候选体范围、直接/委托证据、断言行、正式/隔离动作分列。以固定源码 blob 为锚，非自动删段指令。
- BIR-01-S4-R3-02-ENGINEERING-DISPOSITION.tsv：11 个工程文件，419 个 Python def 条目（含 helper/fixture，60 个有 G 词面命中）、381 个 G 引用行、2807 个 JSON 节点/条目。组件与 accepted case 2449 条按方法名匹配当前测试索引；两条 OCR 完整注解、两条同名浏览方法人工核对。其他匹配仅证明方法名出现，不冒充 suite/class 或执行报告验证。
- 原 FIXTURE-REFERENCES 1514 行、ENGINEERING-REFERENCES 460 行保留；本轮以实际新源码重新定位。未运行 JUnit/Gradle/unittest，静态词法/缩进定位（含部分委托）不是 AST 或编译器调用图，可能遗漏非标准注解、动态调用或跨文件委托；默认保留，禁止按名称直接退役。
- S4 正式分支：KEEP_ALL=原测试与断言保持；KEEP_RETARGET/RETARGET=只改接实际迁后 owner、构造、路径或必要夹具，原正负例、数据、调用次数和时序不变。
- S5：KEEP_NO_DIRECT_G=无直接命中仍保留；SHARED_KEEP_SPLIT=公共/私聊保护保留，专属场景另断；G_DEP_KEEP_OR_BLOCK/INDIRECT_KEEP_OR_BLOCK=专属或间接依赖未证明可整方法退役，保留，无法精确改接则 BLOCKED；G_ROUTE_KEEP_NEGATIVES=只撤已退役 G 正向活动能力要求，公共负例与历史事实保留；FIXTURE_ZERO_CONSUMER_GATE=无剩余保留消费者才删 G helper；DIRECT_G_IMPORT=最后 G 消费者消失才移除 import；FILE_HIT_INDEX=反查入口，不是删除范围。
- 工程 KEEP_REQUIRED/G_NAMED_NOT_EXCLUSIVE/DISTINCT_REAL_GOLDEN/PREDICATE_ONLY_KEEP_SHARED/REFERENCE_ONLY/G_PATH_ONLY_KEEP_SHARED：默认原证据要求保留，G 命名不代表专属；仅明确退役活动能力的存在性要求在 S5 退出，不删除共同谓词/失败注入/其他业务路径。
- 7 个明确 G 场景退役候选（仅隔离）；728 个需拆分/改接/产品范围复核；1907 个保留。合计 2642 个方法位置，不是实际执行测试数。

## 2. 关键测试方法及夹具断接合同

| 文件与现行锚点 | 正式施工 | S5 隔离 |
|---|---|---|
| AiReplyObservationRuntimeProtectionTest.kt 139处 Runtime/port等位置 | 显式 G callback/port/repo 改 R3-01 原组合接缝；同一 scheduler/lease/read owner；纯 P fixture 无 G 注册。保留原断言和测试方法。 | P-only fixture 不构造 G；保留 P 历史任务、OCR、发送、回执、Back 和故障保护；只有确切 G-only 场景、helper 及 import 在无剩余消费者后退出。 |
| PrivateMessagesGoldenClosureTest.kt 167、2275、2833、2857、3011等27处构造 | 167 frozen hash 原值；2275旧G draft lease跨任务拒绝；P主黄金保持。 | 167 G source producer 随 G DTO 退役，历史 hash/ledger 保留；2275 原旧G lease/错误来源负例保留（原 task ID/neutral lease，不改成新 P lease），P主入口独立执行。 |
| ReceivedGreetingsGoldenClosureTest.kt 81/85 | 三黄金保持；85:91–94 generic GestureTerminalReceipt 正负例及97–117调用保持。 | 仅81 paired及85 G primary执行入口断接；91–94 retired/current/command/deferred 共同保护须在既有共同测试中原样保持或证明等效；97–117只退出G injection 调用，有P/B/共同消费者 helper 不删。 |
| ReceivedGreetingsGoldenClosureTest.kt 339/561/569/588/1484/1496 | shared recovery、header、window、backoff、reject zero原断言。 | 全部保留；339仍用两个真实 task identity 验证通用 manager（不等于活动写权）；561/569/588按公共 owner；1484/1496保持 RecoveryScheduler 断言；611 offscreen G locator 仍待专属证明。禁止整文件删除。 |
| BusinessTaskAuthorityProtectionTest.kt 138/152/166/180/195/253 | 六个G flow start/return方法保持。 | 六个G-only场景候选退出；228 stale lease保留；239 releasedLeaseRejectsLateEventFromTheOldTask、270 transferredLeaseAllowsPrivateMessagesToResumeAfterGreetingsReturn 必须保留通用撤权/精确 transfer 负例，用原共同 authority fixture；FakePagePort 无保留消费者才退出。 |
| MomoReceivedGreetingsProtectionTest.kt 1855/1881/1902/1914/1940/3093/3104/3119/3129/3137 | shared fingerprint、G inspector、hash、return evidence混合原断言保持。 | 1855/1881/1902 shared fingerprint完整保持；1914:1933 shared正例保持，1934–1937 G inspector enum仅随G退役；1940:1961 shared subtree正例保持，1964–1966 G inspector状态断言才退出；原外部页面 LIST_ACTIVITY/VIEW_ID 事实保持，不能造替代业务；3093/3104核实际hash owner，3119/3129/3137 shared return stability保留。不得整文件删除。 |
| MomoIdentityProfileRecoveryTest.kt 2054/2109/2313/2588及187/238/377/416/890/934/1024/1057 | identity/row/entry 原证据。 | 2054非私聊目标、2109/2313/2588外部页面与未读事实保持；G特有row/profile场景才退出，共同identity负例保留。 |
| MomoPrivateFollowUpRecoveryTest.kt 612/650/1296/2088 | 原 P follow-up、旧G callback/card证据保持。 | 612/650精确旧lease拒绝、2088游戏招呼卡非消息保留；1296仅G专属provider退出，真实外部卡不得误识别成P composer。 |
| BusinessMessageSessionProtectionTest.kt 5202/5232/5870/6450 | 统一读、physical boundary、owner原断言。 | 6450共同 read drain 防护保留；5202/5232专属边界按真实owner；5870有保留调用者就保留改接。 |
| BusinessPageObservationProtectionTest.kt 269；BusinessRecoveryAdmissionProtectionTest.kt 190 | watcher readiness/retry原保护。 | 仅G watcher特有场景退出，共同no-node/READY/安全观察负例保留。 |
| BusinessRecoveryProtectionTest.kt 221–274、585–608、1333起；AiReplyDecisionAndDraftProtectionTest.kt | G adapter/policy改真实owner；P/reducer/model/history/unknown send保持。 | 仅断G adapter/policy专属输入；历史owner/source hash、共有reducer、stale/错误路由/未确认发送保留；4890 Unicode parse metadata保持。 |
| RunDiagnosticsStabilityTest.kt 4594/4609 | G diagnostic fixture改实际owner；统一观测保持。 | 旧历史标签、ZIP、截图/节点树、资源/隐私/统计保留；仅active producer fixture退出。 |
| BrowseGoldenClosureTest.kt；OcrProtectionTest.kt | 浏览黄金与公共OCR保持。 | 2939/3009同名测试分属 DynamicFeedRecoveryStartupScrollPolicyTest:2896、DynamicTabStartupScrollPolicyTest:2949，均保留；850/863完整 org.junit.Test，854/856/858/859及865/866断言保持。 |

## 3. 写授权逐断言断接

正式 S4 不改变任何授权正负例。仅 S5 工作树原 G 活动权限不再存在，scope/lease/run/mode/READY/monitor 的原安全门禁不变。RuntimeAuthorizationProtectionTest.kt:
- 464 greetingsLeaseCanNavigateButNeverMutatePrivateComposer：468 P composer允许、471 exact lease、472–473 G不得写P composer原样；474–475 G GLOBAL_NAVIGATION/AUTONOMOUS_GESTURE成功期待仅在S5改null并验证callback从未运行。
- 479 verifiedGreetingComposerRequiresTheExactCurrentAiLease：485 P禁G、488 G禁P、493代次失效、495旧lease失效、500错mode、503/504 release保留；489/490/502 G正向允许改false/null；496/505 dispatched变0且实际不调用callback。旧ID拒绝而非伪造新P成功。
- 其它通用 TaskCoordinator 任意ID及历史/只读验证不等于G活动入口；既有 transfer/release、跨route/mode与旧代次负例保持。

## 4. 工程检测精确产品范围差异

### 4.1 verify_business_results.py / business_capability_evidence.json / test_engineering_delivery.py

正式分支13组能力、3黄金原样；仅S5副本：
1. verify_business_results.py:9 CONTRACT_IDS仅去字符串 greetings，11 GOLDEN_CLOSURE_IDS同样仅去 greetings；18–19 exact capability set、33–45 exact closure set/one distinct suite+case机制不变，35说明改为private和browse；原报告读取、失败/error/skipped/重复/空证据拒绝保持。
2. JSON仅撤 capabilities.greetings 键、golden_closures.greetings 项、trace_suites 中 ReceivedGreetingsGoldenClosureTest 一项、accepted_cases 中原G primary对应要求（先保留§2共同保护）；schema 1、其余12能力、P/B exact golden case保持。component_cases 不得整键删G-named suite，按实际保留/已批准退出方法逐项映射；其它 capability 中 G-named suite须保留真实共同方法报告或证明现有等效实际执行 suite+case 后精确换项，不删其它能力、不用空测试。TSV 有当前JSON pointer和值；不得按偏移后的旧数组索引机械删。
3. test_engineering_delivery.py BusinessResultsTest.setUp:349–353仅S5去greetings项（capabilities来自CONTRACT_IDS）。362–368、370–378、386–402、412–433 XML只去 GreetingsTrace 元素；386–402失败注入继续分别遍历PrivateTrace/BrowseTrace；404–409 alias注入改 browse映射到private，仍断言 distinct suite/case错误；380–384 media缺失及无报告负例保持。其它CI构建、CodeQL、上传、签名规则不变。
4. 不修改正式 CI job/branch gate；S5真实执行原适用门禁和双APK，保留真实报告。source export workflow 66/74/77仅撤G专属分类名字，已迁 shared/navigation/MomoNavigationEvidenceInspector 共享取证不删。

### 4.2 其它架构检测

| 文件 | 定位与保护 |
|---|---|
| test_ai_boundaries.py | 33 policy路径、132/144/170/182/190/214/254/329/338；正式改实际policy/registry/source owner；S5仅G存在谓词退出，unknown policy拒绝、P history、AI不接管页面/手势/发送、共享source proof保持。 |
| test_entry_authorization.py | 18–19 NAV/WORKFLOW、136/159/180/200/302/615/626；正式retarget G card/lease/readiness；仅G目标存在谓词退出，P followup、错误页、最终安全gate保持。 |
| test_gesture_safety.py | 331/334读取W；S5仅去W文件读取，remaining adapter/GestureApi遍历与违规拒绝保持。 |
| test_lifecycle_recovery.py | 97/219/243/295/353/538/575/922/1430；G verifier/watcher/route仅断G项，P/B checkpoint、旧回调、共同owner与profile安全保持。 |
| test_responsibility_ownership.py | 30–31/125/129/269/335–336/386/408/425/609/655/662/846–848/865/1344/1370–1371；正式按真实迁后owner重定位；S5只退役G owner登记及存在性，剩余唯一性、禁止重复/越层、P模型失败恢复保持。 |
| test_page_observation.py | 17/18/20、30/84/633/692/778/800；G专属存在要求退出，公共event pipeline/profile/window/P安全保持。 |
| test_observability.py | 207/216 G workflow/recorder存在性仅S5退出；240/617混合queue/owner evidence保留，不撤共享节点树/归档/故障证据。 |
| verify_boundaries.py | 225–226测试文件准入项必须与实际混合文件一致（两个G命名文件均含共同保护，不能直接删）；972/977、1233/1267、1407/1444/1508、2116–2158、2172–2175、2216/2240、2343–2346、2685等按迁后owner重定位；S5只撤G存在性/注册项，P/B/shared require_order、禁止绕过、唯一入口、状态owner原检查继续执行。 |

## 5. 核销边界

本批提交逐方法、夹具、规则及JSON条目证据与已确定操作。未运行测试/编译；方法体范围与委托非编译级证明。7个明确G场景候选之外，未批准其它整方法/文件退休；728个混合/间接/产品范围复核条目仍不得凭词面断开。尤其跨文件fixture、G-named文件中的共同断言、实际suite/class及工程规则的迁后精确断接证明仍待R3-03最终核销。最终S5只能使用S4-B实际SHA重新锚定的白名单。原S5 FAIL、全量闭合 BLOCKED、施工准入 NOT_READY；不得增加第四批或转交Codex自行裁决。
