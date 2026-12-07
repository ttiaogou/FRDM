# BIR-01 R2-07B：混合分支切割、闭包与端口接线补充

状态：PARTIAL / NOT_FOR_IMPLEMENTATION。仅设计，非施工授权。基线 e780c2679c6e163a2e185dcd417c2ebe66675915；Runtime blob e53c6f4bb40fa7a78a7b6a7b8f09ec2809d40666；Adapter blob 4ebd2cf0ea350532efac77899eda32e6db29d136；Components blob 65bfac99de211a776575bdbb2c78815a15eb1089。路径简称、目标包及优先约束沿用 R2-07A。新增方法名是目标设计，不是现存代码。17 条切线见同目录 BIR-01-R2-07B-BRANCH-CAPTURE.tsv；每条记录实际旧位置、输入、捕获依赖、控制流、状态保护和旧位置处置。尚未完成编译级签名闭合，不授权 Codex 自行选归属。

## 1. 主干切割的控制流

并行提交 f21e36cd 已增加 `BIR-01-R2-07B-RUNTIME-BRANCH-CLOSURE.md`（07B-1）。本续页的 B01–B10 是同一切线的结构化输入/输出索引，不代表新建第二方法；重叠设计统一沿用 07B-1 的 handleActivePage、prepareRead、resolveGreetingBoundSendRead 等命名。B03 招呼延期由 G 承接、跨业务状态清理由 I 接入；B04/B05 原专属分支同 07B-1。07B-1 关于 shared quiet generation/task 与全局交互安静门的纠正优先，禁止把这些状态随招呼删除。B11–B17 补充 batch/draft 与平台生命周期。

B01 是原 active greeting、未确认 inbox return 的处理块；在原调用点保留该外层门禁。handleActivePage 的 true 表示原分支已经消费（包括原等待、失败和调度 return），false 仅表示 DETAIL_READY 继续后面的原共享流程。输入中的 ordinaryInboxRouteConfirmed 必须由原 inspection、matchedRouteId 与 messageListRecoveryRoute 证据计算，不能简化为普通页枚举。身份重检与 entry-card readiness 的判断顺序、两次 quota boundary gate、所有 decision 的 retry delay、purpose 及 continuation 原样。quota、handoff、return 的现有配对 owner 通过精确回调接入，不搬入共享读取器。B02/B03 是配对过渡，不是招呼内部导航；尤其 B02 的真实返回核验→清 veto→私聊 claim→保存两边 yield→finish→私聊 resume 顺序不可变。

B06/B07/B11：招呼读取许可、批次绑定及 baseline 归原 flow owner；公共 read/OCR coordinator 仍唯一。不能把 active OR retained binding 缩成 active only；不能把旧 WINDOW_STALE/私聊 composer/search/observed detail 等先行分支挪到专属 gate 之后。B08/B12 的同一 requestOcr flight 保留，由回调输入携带原 binding、visit/run、original snapshot、fresh snapshot；强制调度、limit、sendConfirmation、baseline 与失败/timeout 参数完全继承原调用。只迁出业务验证及消费，不增加第二 OCR 请求或替代读取实现。

B09/B10/B13/B14：公共 AI 草稿/发送确认/账本保持 R2-05 唯一 owner。历史发送先核实原来源，而非新的普通 matcher；中性 ReplySourceEvidence 按 R2-05 转换，不改 hash 或历史记录。原 current-only 回调与捕获 lease 检查保留；confirmed 才记录发送；UNKNOWN 只复核，不重发；无发送终态不产生 receipt/quota。sample 不视为发送成功。原 no-send 返回需原 marker、visit/window、无 pending send/control/draft。切出专属分支后原私聊观察和历史路径不得被错误提前消费。

## 2. 端口的精确生产接线

ChatPagePort.kt:10–49 类型与 94–290 专属方法及所有 overload 迁入 receivedgreetings/ports/ReceivedGreetingsPagePort.kt；51–91 公共接口保持原位。原 default 与 guard 不变。Runtime 构造 :95 增 required receivedGreetingsPagePort；:365–368 flow 使用它；ReceivedGreetingsTaskFlowController:5,44 与 ReceivedGreetingsTaskExecutor:3,17 改专属类型。AppCompositionRoot 使用既有依赖实例构造原适配器专属 workflow，不复制 gateway/coordinator/repository。全部已核实 Runtime 的 qualified 调用点见 BIR-01-R2-07B-PORT-CONSUMERS.tsv；共享调用保留 chatPagePort，专属调用换 receivedGreetingsPagePort。TaskExecutor 全部 pagePort 调用是专属，Flow 仅向 executor 转发。

已核实的 fixture 类型：AiReplyObservationRuntimeProtectionTest:11569 FakeChatPort、12092 DeferredChatPort；PrivateMessagesGoldenClosureTest:6646 FakeChatPort；ReceivedGreetingsGoldenClosureTest:186 GoldenPagePort、1188 FakePagePort、1819 SharedGreetingsFlowPagePort；BusinessTaskAuthorityProtectionTest:290 FakePagePort。原实现同时需要两类 API 时分别 implements 两接口，构造注入明确传原 fixture 实例，不引入默认 cast。PrivateMessagesGoldenClosureTest:6965、ReceivedGreetingsGoldenClosureTest:1847 的 super<ChatPagePort> 专属调用换 super<ReceivedGreetingsPagePort>；保留原验证行为。其余 constructor/fixture 的全反向引用仍须闭合，不可宣称此列表完整。

## 3. Adapter 生命周期与共享实例接线

B15–17：目标仍 A/receivedgreetings/MomoReceivedGreetingsWorkflow.kt，不另建并行 Adapter。原 Adapter constructor 136–170 的 rootAccess、AccessibilityGateway、GestureApi、只读调度、targetPackage/activityClass/dp、日志、filter settings、readiness、lease capture、OCR 等依赖继续使用同一实例，专属 repo 与 readiness/filter 仅供现有专属职责；公共能力不反向依赖 workflow。Components:122–137 移除仅招呼的 checkpoint store 及参数，保留 ContactIdentityManager/inboxIdentity/sequence/sampleStore。Components:482–489 独立 greeting capture 实例迁至 workflow，原共享 lock 及 :521 reset 语义必须保持；Adapter:315–338 readiness 是中性观察证据（private pending OR exact greeting pending；windowId 优先原 private inflight 否则 greeting），不是额外写授权。

Adapter:8590–8633 原 receipt 清理与 :408–428 同步方法迁移时必须使用同一实际 lock，所有读写一起改接；保留 volatile 及原回调时序，禁止一半使用 adapter monitor、一半使用 workflow monitor。lastSayHiNavigationEvidenceSignature/lastMomoNavigationEvidenceAtMs 涉及共享诊断，留共享 owner 并保持原 reset 时点。Adapter:8634–8684 统一 session lifecycle 仍是原装配入口；同步 begin 即使 null 也调用 positionMemory.beginRun，异步仅非空时调用；事件先记录招呼 row evidence 再原 sample。finish 异常与归档关闭顺序不变。将来删除招呼仅断专属 hook，不删除公共生命周期。

## 4. 外部接入与并行私聊方案冲突

精确外部源引用补充见 BIR-01-R2-07B-INTEGRATION-REFERENCES.tsv（原始命中作为定位，不把 history/tag 全当活跃依赖）。AppCompositionRoot:128,196,199,215,412,427,432,441,567–568,830–844,1016,1189,1191,1289；UiWriteAuthorization:10,80,89；RunSessionCoordinator:442。明确区分 DI/route registry/授权 scope/停止清理与历史诊断标签；实际退役实验前才核销活跃接入，历史解码保持。外部接入不允许成为第二份调度、恢复或授权机制。

并行 private-messages-independence 的 R2–R4 已存在；其中 features/privatemessages 与 B/privatemessages 目标路径、配对配额/route state 的归属需要统一裁决。本轮只记录冲突，不覆盖私聊材料，也不重复施工。最终以两业务单一共享权威、各自独立状态、单个接入点为准。

## 5. 未闭合范围与验收

本轮实际推进主干关键分支切割及上述生产端口调用映射，仍未完成 Runtime:1364–1548、1948–2057、2199–2418、2469–3014、5342–5534、5535 起事件调度的全闭包，以及 Adapter 其余跨宿主依赖、完整测试/工程接线、全仓 reverse graph 与共同包名冲突裁决。静态逐行索引不等价于编译器引用图；没有完整本地 checkout，未运行编译/CI/真机、删除实验。不把剩余推理转交 Codex，不进入 R2-08，不宣布 READY。对所有切线须保留原 golden assertions、安全 guard、原失败/不确定分支、原回执及计数边界。施工顺序与确切完整签名待 Chat 闭合后冻结。
