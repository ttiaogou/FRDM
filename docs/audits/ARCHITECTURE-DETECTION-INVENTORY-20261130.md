# PP 现行检测基线盘点 — 2026-11-30

## 1. 基线锁定

- 仓库：`ttiaogou/FRDM`
- 分支：`PP`
- 盘点 HEAD：`af60fbfe415608e2a649c28e9b89aa74fb29c5c6`
- 提交：`Fix greetings return private lease handoff`
- 初始检出：干净（`git status --short --branch` 仅显示 `PP...origin/PP`）
- 本盘点类型：只读源码、CI 与测试发现盘点；不修改生产源码、手势/算法、安全断言、页面指纹、默认配置或业务行为。

本次通过 Python `unittest` loader 进行测试**发现**，未执行测试方法。共发现 `tools/architecture/test_*.py` 下 166 个用例，分属 38 个模块。另用 Git 工作树静态清点 Kotlin 测试源：当前只有 3 个业务黄金闭环测试文件、1 个 `TestSourceResolver.kt` 和 5 个设备日志 fixture；没有找到 Gesture Core/Runtime 的 Kotlin 测试文件。

## 2. CI 实际执行入口

主要流程定义于 `.github/workflows/android-build.yml`：

| Job / 步骤 | 实际入口 | 保护用途 |
|---|---|---|
| `arch-guard` | `python3 -m unittest discover -s tools/architecture -p 'test_*.py' -v` | 运行当前 Python 架构/集成/治理检查 |
| `arch-guard` | `python3 tools/architecture/verify_boundaries.py --root . --show-advisories` | 对生产源码和 Gradle 文件执行架构静态边界扫描；大类 LOC 只报告 advisory，不阻断 |
| `arch-guard` | 解析 `app/src/main`、`ocr-plugin/src/main` 的 XML | Android 资源语法检查 |
| `test` | `:business:test`、`:core:test`、`:gesture-core:test`、`:gesture-runtime:test`、`:app:testDebugUnitTest`、`:ocr-plugin:testDebugUnitTest` | Gradle 单测任务；当前测试源实际分布见第 5 节 |
| `test` | `python3 tools/architecture/verify_business_results.py` | 根据 Gradle XML 报告要求 3 个业务黄金用例实际执行、通过且未跳过 |
| `build-freedom-apk` / `build-ocr-plugin-apk` | `:app:assembleDebug` / `:ocr-plugin:assembleDebug` | 两个 APK 的构建；PP push 还做可选固定证书校验并上传 candidate artifact |
| `codeql` | Kotlin/Java 编译及 CodeQL 分析 | 静态安全与代码质量扫描；`.github/workflows/codeql.yml` 是无触发的兼容 stub，主工作流才是实际入口 |
| `publish-apks` | 依赖 `[test, build-freedom-apk, build-ocr-plugin-apk, codeql]` | 只有测试、两个 APK 构建和 CodeQL job 都成功后，才发布 verified APK artifacts |

`.github/workflows/export-pp-source-txt.yml` 是 PP 源码文本导出工作流，不是架构/业务质量门禁。

## 3. 按四组目标盘点

### A. 架构边界

**现行保护：**

- `verify_boundaries.py:inspect_project()` 校验模块清单与 Gradle 依赖方向、OCR 主应用/插件隔离、手势 API 与命令构造/派发所有者、Feature/Adapter/Data/UI 依赖边界、App composition root、状态所有权及恢复事务。
- 同一扫描器继续校验 P0–P7 权威对象/创建路径、页面观察与任务生命周期所有者、UI 写授权、恢复 adapter 注册/统一事务、legacy bypass、统一无障碍回调、统一业务事件入口、checkpoint 验证及 OCR/配对任务恢复约束。
- `test_verify_boundaries.py` 提供大量有效/无效生产图以及缺失、重复、绕过等变异断言；`test_pp_r05/r06/r07_integration_acceptance.py`、`test_pp_r09a_repository_acceptance.py`、`test_pp_r09c_authority_acceptance.py`、`test_pp_r09d_recovery_acceptance.py` 补充 owner/wiring、依赖边界和恢复准入负例。

**性质与边界：**主要是源码扫描和测试夹具上的结构/符号/调用顺序断言，不是 Kotlin 编译器级调用图，也不能证明 Android 运行时所有动态路径。Gradle 构建与 CodeQL 是互补证据。

### B. 动作安全

**现行保护：**

- 架构扫描检查唯一 `GestureApi`、命令/规范构造者、validator token 所有者、Android `dispatchGesture` 唯一派发、Feature 不直接访问 Android Accessibility、统一无障碍回调、任务/代次/写授权等边界。
- `test_verify_boundaries.py` 与 `test_pp_r09a/r09c/r09d` 有直接绕过、重复 owner、未授权路径等负例；三条业务闭环也使用受控测试端口，覆盖业务结果链上的动作提交反馈。

**关键覆盖缺口：**当前 Git 工作树没有 Gesture Core/Runtime 的 Kotlin 测试源。`gesture-core/build.gradle.kts` 显式 include 的 `GestureGeometryPolicyTest.kt`、`GestureDynamicsPolicyTest.kt`、`HorizontalSwipePolicyTest.kt` 均不存在；`gesture-runtime` 的 `src/test/kotlin` 目录/测试源也不存在。CI 虽然调用 `:gesture-core:test` 和 `:gesture-runtime:test`，源码清点显示没有相应算法行为用例可发现。因而当前能确认的是“入口/所有者/越权边界有静态保护”，**不能确认手势几何、动态轨迹、横滑参数、命令编译和执行回调有现行算法行为回归保护**。

该缺口仅登记，不在本盘点中添加测试或改算法。它是第二步动作安全收敛时的首要补证项；解决方式应新增/恢复验证语义结果的行为测试，不应恢复历史源码指纹冻结，也不得修改或放宽算法、安全断言来让门禁通过。

### C. 业务闭环

**实际主入口：**`business_capability_evidence.json` 将 13 个能力 ID 映射至三个黄金 suite；`verify_business_results.py` 检查这三个 suite/case 出现在本轮 Gradle XML、没有 failure/error/skipped，并要求映射完整。

| 主入口 | 当前活动用例 | 主要结果保护 |
|---|---|---|
| 私聊 | `PrivateMessagesGoldenClosureTest.readsConfirmsCountsReturnsAndContinuesToNextPrivateUser` | 可验证消息作为上下文、回复/发送确认、计数、返回及继续下一个私聊目标 |
| 收到的招呼 | `ReceivedGreetingsGoldenClosureTest.handsOffReadsConfirmsReturnsToPrivateAndCountsOnlyConfirmedGreeting` | 招呼读取、发送/返回确认、去重计数、完成后交还私聊并续接 |
| 浏览 | `BrowseGoldenClosureTest.readsObjectPagesImagesConfirmsReturnAndContinuesNextObject` | 图片页变化确认、Back 后原列表位置稳定、确认返回后继续下一个对象 |

这三项是 Kotlin 生产组件组合/fake port 的业务行为回归，不是 Android 真机完整导航重放。真机验收仍应独立记录。

**清单与实际源码不一致：**`TEST-OWNERSHIP-LEDGER-20261130.tsv` 有 371 行测试文件记录，其中 57 个路径当前存在、314 个路径不存在；存在项包括 54 个 Python 架构测试文件、3 个 Kotlin 黄金闭环和 `TestSourceResolver.kt`。该 TSV 是历史/归属映射材料，不是当前可执行测试清单。`TEST-REBUILD-BASELINE-20261130.md` 记录 37 个活动架构检查文件；本 HEAD 的 unittest loader 实际发现 38 个模块、166 个用例。该差异需在后续测试收敛批次按当前执行结果校准，不能据旧台账宣称那些缺失 Kotlin 测试正在保护算法。

### D. 交付检查

**现行保护：**

- Gradle XML 报告汇总与 `verify_business_results.py` 阻断缺失、失败、错误、跳过的黄金闭环测试。
- `build-freedom-apk` 与 `build-ocr-plugin-apk` 分别构建 APK；PP push 条件下执行签名校验并上传 candidate artifacts。
- `publish-apks` 依赖所有必要测试、两个 APK 构建及 CodeQL 完成，因此最终 verified artifacts 有交付汇合门禁。
- `test_pp_r09f_apk_delivery.py` 的 6 个 Python 用例覆盖 workflow 结构、签名/构建/上传顺序及失败遮蔽等脚本契约。
- XML 解析和 CodeQL 作为交付辅助检查。

**需区分：**candidate APK artifacts 可在测试 job 完成前生成/上传，但最终 `publish-apks` 等待 `test` 与其他 job；不可把 candidate artifact 当作完成验收的 verified APK。真机验收、用户可见业务成功与页面时序不由单测/静态检查/构建替代。

## 4. 历史冻结与非活动检测记录

- `test_pp_r00_freeze.py` 当前没有活动 `test_*` 用例；其 469 项快照和历史迁移断言只保留为 `historical_*` 方法。32 个 Python 模块导入 `git_blob`，但源码调用审查未发现活动用例传递执行这些历史 hash/逆迁移断言。
- `test_m04_media_click_freeze.py` 当前仅有 `test_retired_manual_media_entry_is_absent` 活动用例，用来防止旧手动媒体测试入口复活；哈希、点击区域和派发顺序冻结不执行。
- `verify_boundaries.py:agents_integrity_violations()` 仍存在，但 `inspect_project()` 不调用它；引用它的完整性测试为 `historical_*`，因此不属于现行架构 gate。
- `pp_r01_contracts.json` 仍记录历史文件/blob 信息，并被文档提及；当前 CI 没有活动的 R01 精确源码冻结测试。

以上属于“历史材料仍在仓库”与“当前门禁实际运行”的区分。本轮不删除、不移动、不改名任何测试、检查或历史记录。

## 5. 本轮发现、风险与后续输入

1. **高优先级覆盖缺口：**手势算法行为测试源缺失，尽管 Gradle workflow 调用 gesture test tasks；需要先核实 CI 实际 task outcome（测试报告是否 `NO-SOURCE`），再授权补上算法结果测试。不得因此恢复精确源码 hash 冻结。
2. **测试归属资料过期：**371 条测试路径中 314 条当前不存在，另一个重建基线的 Python 活动模块数与当前 loader 差 1。后续应把活动测试与历史候选分开，清单仅记录当前可执行保护，缺失用例列为恢复候选而不是既有保护。
3. **保护类型不能互相替代：**架构 gate 保护模块/调用边界；算法测试保护输出行为；黄金闭环保护业务结果；CI 构建及报告门禁保护交付；真机记录保护设备路径。不得把其中一种的通过报告为其余类型已验证。
4. **治理检查点不可读：**当前检出的 `docs/audits/AUDIT_CHECKPOINT.md` 文件包含 NUL 字节且不是 UTF-8 文本。为避免覆盖未知内容，本轮不更新该文件；相关当前状态仅记录在本盘点及交付报告中。

## 6. 变更范围

本文件最初记录第一步的基线盘点。第一步和第二步均未修改生产实现、手势算法、安全断言、页面指纹、默认配置、业务测试或 CI；其阶段状态见下文更新。

## 7. 第二步：确认四组目标与边界（2026-12-01）

本节将用户确认的四组目标落为检测职责边界。分组决定“哪类事实由哪个保护入口负责”，不预设测试文件数量，也不授权删除、改写或放宽现有检测。当前 `AGENTS.md` §0、BGP-04/05、现行手势边界说明和业务黄金闭环记录支持以下划分。

| 组别 | 负责保护的对象 | 检测边界与合格证据 | 不由本组证明 |
|---|---|---|---|
| **1. 架构边界** | 模块依赖方向、组件职责归属、状态/操作权所有者、统一入口，以及禁止越层访问和绕过既有入口的边界 | 以精简的架构检查确认依赖与权责边界成立，并能对越层调用、重复 owner、绕过入口等独立违规给出失败结果。检查契约应描述禁止的依赖/权限/入口关系；检查实现可随合法重构调整，不将路径、哈希、固定代码片段、局部方法形状作为保护对象 | 手势输出质量、业务闭环完成、Android 设备实际行为；结构检查通过不能替代这些结果验证 |
| **2. 动作安全** | 手势唯一执行通路及其页面/窗口/目标新鲜度和授权边界；无障碍事件的统一入口；关键操作授权；手势算法行为 | 分为两类互补证据：①边界检查确认只有既定 API/owner 能构造、审批、派发动作，无障碍回调和自动化写入口不绕过统一入口/授权；②行为测试通过输入条件和可观察输出验证算法与执行结果。行为测试检验几何、轨迹/动态策略、横向滑动等语义结果，不要求固定源码形状来充当行为证明。两类证据各自有清晰 owner，不重复证明同一个事实 | 架构全貌、完整私聊/招呼/浏览成功、真机系统事件链路；业务闭环中的动作意图确认不等于再次测试手势算法 |
| **3. 业务闭环** | 用户能完成的业务结果、关键因果顺序、确认后计数/持久事实、失败恢复和任务交接 | 以私聊、收到的招呼、浏览三条黄金测试作为业务主入口。支撑测试必须归属某条黄金闭环，并说明它保护的独立失败场景及该场景未被黄金测试覆盖的原因；同一业务结果已有主入口保护时，重复断言可合并，但需先有等价覆盖证据。黄金入口验证组合业务结果，不复制架构边界扫描或手势算法测试 | 模块依赖正确、唯一系统派发通道、APK 可构建、真机验收已完成；单元闭环通过不能声称真机完整导航通过 |
| **4. 交付检查** | 必需检查确实执行且通过、三条黄金用例真实执行且通过、Freedom 与 OCR plugin APK 构建，以及发布依赖关系 | CI 报告必须区分成功、失败、缺失/跳过和未完成；只有要求的检查和测试实际执行、通过且构建成功，才满足相应软件交付门禁。CI/静态分析/单测/构建是各自独立证据，需在报告中列明。真机验收记录独立维护，并按受影响范围标为通过、失败或 `NOT_RUN` | 真机行为、系统/第三方应用运行兼容、用户验收；任何 CI 绿灯都不能代替设备记录 |

### 7.1 组间归属规则

- 同一条链可以被多组引用，但每个断言只由其对应组承担：例如架构检查证明无障碍与手势只有规定入口/owner；算法行为测试验证算法的可观察结果；黄金闭环只验证业务按预期提交动作并完成结果；交付检查只验证上述证据实际执行且满足门禁。
- 如一个故障同时触及多组，按根因和被保护事实拆分证据，不复制同一断言以制造覆盖数量。报告可交叉引用一个证据，但不得把它改称为其他组的验证结果。
- 支撑测试是否保留，以“独立失败场景 + 当前没有等价主入口断言”作为依据；测试名称、文件、历史归属或源码相似本身都不足以判定重复或可删除。
- 任何收敛必须保留独立的边界违规、动作授权/绕过、业务失败恢复、缺测/跳过和构建失败拦截能力。没有证明等价覆盖前，只能登记候选，不得删除或停用现有文件、用例或检查。
- 明确禁止为了让检查通过而修改或放宽手势算法、业务行为、页面指纹、安全断言或测试预期。检测若与经确认的真实行为冲突，登记冲突并定位检测问题；不得通过降级被保护行为、移除断言或伪造成功来消除失败。

### 7.2 按此边界确认的现状与后续输入

- 架构边界、统一无障碍入口、手势 owner/唯一派发和业务黄金用例执行已有相应检查或门禁；各项覆盖仍须按具体失败场景核实，不能以检查数量代替有效覆盖。
- 当前工作树未发现 Gesture Core/Runtime 算法行为测试源。故动作安全组存在明确的行为证据缺口；后续需新增/恢复语义结果测试并确认其执行，不能用架构检查、历史源码冻结或放宽断言替代。
- 业务组已有三条黄金用例作为主入口，现存其他测试应先映射到独立失败场景；本步骤只定边界，不判定或删除具体支撑测试。
- 交付组当前包含 Python 架构套件、Gradle 测试及业务报告校验、两种 APK 构建和 CodeQL。CI 通过记录只证明对应 commit 的工作流任务结果；真机证据单独登记。

### 7.3 本步骤结论

四组边界已确认，可作为第三步逐项核对现行检测的判定准则。收敛方向是减少同一事实的重复保护，同时补齐独立关键失败场景；不是减少边界种类，也不是以源码冻结取代行为证明。本步骤未改变生产源码、算法、安全断言、业务行为、页面指纹、默认配置、测试或 CI；未删除、停用、跳过或放宽任何检查。

## 8. 第三步：R00 与 M04 历史冻结残留处置（2026-12-01）

本步骤只移除已经确认不应作为现行保护的精确源码冻结逻辑，并保留其仍被使用的辅助能力和独立保护边界；不修改生产实现、算法、业务行为、安全断言、页面指纹或默认配置。

| 项目 | 处置 | 保留的现行保护/用途 |
|---|---|---|
| R00 快照冻结 | 从 `test_pp_r00_freeze.py` 移除基线 manifest 校验、源码树清点、S0/S1 文件哈希比对和历史变异用例 | 保留 `git_blob` 通用函数：32 个架构测试/fixture 模块仍导入该函数。它只提供 Git blob digest 计算，不执行 R00 源码冻结 |
| M04 点击冻结 | 从 `test_m04_media_click_freeze.py` 移除专用文件/区域指纹、点击顺序扫描器及其历史断言 | 原样保留活动 D-08 `test_retired_manual_media_entry_is_absent`，防止已退役的手动媒体测试入口复活 |
| 历史数据与文档 | `pp_r00_freeze.json`、`m04_media_click_freeze.json` 仍留在仓库，标记为历史证据；相关审计说明注明不再由当前检查执行 | 不删除或重写历史记录；任何仍被 CI 读取的 R01 精确内容保护不在本步骤范围内 |

处置后 unittest 发现范围不变：R00 模块没有可发现测试方法，M04 仍只有 D-08 一个活动测试。没有删除测试文件、活动用例、生产文件或 CI 检查；没有通过放宽断言使检查变绿。第三步的验证结果与本次 commit/CI 状态在交付报告记录。

## 9. 第四步：按四组归并现行检测（2026-12-01）

### 9.1 归并口径

本轮按“被保护事实、独立失败场景、当前检测入口”归组，不依据文件名或历史批次名称决定去留。归并后，一个事实有一个主责任入口；其他入口若验证主入口自身的拒绝能力，作为该责任入口的测试支撑记录；若保护的是不同失败场景，则单独保留。只凭相似源码 token、文件名或测试位置不能证明两个检测等价。

| 组别 | 主责任入口 | 当前支撑 | 已确认的重叠及处理判断 |
|---|---|---|---|
| **架构边界** | `verify_boundaries.py:inspect_project()`：模块依赖方向、分层、composition root、状态所有权、P0–P7、恢复边界与禁止旁路的生产源码扫描 | `test_verify_boundaries.py` 对 scanner 的有效/无效图与独立违规做变异验证；R05/R06/R07/R09A/R09B/R09C/R09D、AI gateway/policy、L09 等用例验证特定 owner、wiring 或独立入口边界 | R09A 的精确模块依赖契约与主扫描器的依赖检查部分重叠；其额外源目录覆盖、排除目录藏代码、附加 owner/wiring 及图环检查仍有独立检查意图。R09C 的 dispatcher/capability owner 与 P0/P1/UI 写授权部分重叠；它另测特定组合 wiring、路由守卫和新绕过。R09D 的事务/代次/恢复接纳部分与 P6/P7/自动恢复约束重叠，但对指定异步回调、OCR 当前结果和招呼中断草稿另有明确失败变异。当前证据不足以删除或折叠这些负例；全部暂按架构组主扫描器的支撑测试保留，并标为逐断言复核候选。 |
| **动作安全** | 架构扫描中的 Gesture API、构造/校验/派发 owner、统一无障碍事件入口和写授权检查，负责“谁能发起/授权/派发” | 三条黄金闭环仅证明业务链提交动作后结果被确认；当前没有 Gesture Core/Runtime Kotlin 算法行为测试源 | 架构扫描与行为测试不是重复检测。动作授权/派发边界已有静态拒绝检查；几何、动态轨迹、横滑距离等算法行为仍缺测试，不能用架构断言、业务闭环或 Gradle 空任务替代。补充行为测试应是后续新增证据，不在本轮改算法或断言。 |
| **业务闭环** | `PrivateMessagesGoldenClosureTest`、`ReceivedGreetingsGoldenClosureTest`、`BrowseGoldenClosureTest` 三条黄金用例；`verify_business_results.py` 确保三者本轮真实执行、通过且不跳过 | `test_business_results.py` 对报告缺失、跳过、失败、映射别名和故障注入进行拒绝验证；业务身份、草稿、OCR 回调、恢复事务等测试按各自独立失败边界作为支撑 | 黄金用例保护端到端业务结果；小型支撑测试只有在主用例未覆盖的独立失败场景下成立。源码扫描里关于业务 wiring/入口的检查归架构组，不重复计作业务结果覆盖。当前尚无经逐场景证明可合并的重复业务断言。 |
| **交付检查** | Android workflow 的 unittest/边界检查、Gradle 测试报告校验、两个 APK 构建、CodeQL 和 `publish-apks` 依赖门禁 | `test_pp_r09f_apk_delivery.py` 验证交付 workflow 的独立 runner、签名、依赖顺序和失败遮蔽 | 交付组负责检查确实运行、通过和 APK 成功构建，不替代前三组的保护事实。D01/R10/R11 等诊断/截图/导出检查按其具体责任事实归架构边界或业务支撑；CI 中它们的执行状态由交付门禁承载，不因此重复归类。真机验收另行登记。 |

### 9.2 本轮可安全收敛结论

1. 将 `inspect_project()` 定为架构生产扫描的唯一主入口；`test_verify_boundaries.py` 是该入口的测试，不把其中每条变异用例误算成额外生产检测器。
2. R09A/R09C/R09D 属于架构组的专项支撑测试，不与中央扫描器并列称作新的架构边界类别。它们有对中央扫描器未完全等价的变异路径，现阶段不删、不停用、不放宽。
3. `test_business_results.py` 是三条黄金用例的交付报告验证器，不是第四条业务闭环；业务主保护仍是三条黄金行为测试。
4. `test_pp_r09f_apk_delivery.py` 保护交付工作流脚本契约，不替代 APK 构建本身；构建结果仍以 CI Gradle task 为准。
5. 现有检测里没有足够的等价性证据支持安全删除或合并某个活动测试/检查。故本轮不移除或改写活动断言，不修改检查配置，不按文件名清理。登记重叠是为后续按失败注入逐项验证，不把“同组”当作“重复”。

### 9.3 待后续逐场景验证的候选

| 候选重叠 | 可接受的合并证明 | 当前状态 |
|---|---|---|
| `inspect_project()` 的模块依赖扫描与 R09A `graph_violations()` | 对每种 forbidden/missing edge、模块缺失、环路注入，证明保留单一入口仍拒绝；并保留源树扫描及 excluded placeholder 的独立检测 | **未证明等价；保留现状** |
| 中央 P0/P1/UI 授权检查与 R09C `authority_violations()` | 对额外 dispatch、lease 构造、入口构造、路由守卫移除、无 barrier 发布分别注入；证明统一 scanner 各自拒绝，且不靠固定整段源码形状取代行为保护 | **未证明等价；保留现状** |
| 中央 P6/P7/恢复边界与 R09D `violations()` | 将每项 generation、回调 token、OCR 结果新鲜度、checkpoint 身份、招呼通知期间草稿保留负例映射到独立失败场景，确认任何合并均保留所有拒绝结果 | **未证明等价；保留现状** |
| 三条黄金用例与业务支撑用例 | 证明同一业务后置条件和对应退化注入均由黄金入口拦截；支撑用例不可只因断言文本相同而删除 | **需逐测试映射；本轮未发现可直接合并项** |

### 9.4 本步骤完成范围

本轮完成了当前活动检测的四组归属、主责任入口、重叠关系和可接受的等价证明标准。源码与测试执行逻辑未修改；未新增、删除、停用或放宽任何检查。手势算法行为测试缺口和真机验收状态仍按前文登记，未由本次归组推定为已覆盖或通过。
