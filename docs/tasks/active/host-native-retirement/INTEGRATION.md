# 共同整合与最终验收任务书
# 共同施工约束
代码基线 72536f7c095da6457c58c76ba9539f0b532b4ed8；行号均指此提交，不是修改后的行号。先读 AGENTS.md、00 节、RESPONSIBILITY_MAP、治理三件套及涉及的 01–08 节。以实际源码定位符号。只做减法；不改业务规则、页面指纹、时间、手势算法、输入/发送安全、持久化合同，不新建管理层/兼容层/代理/目录（生产）。不恢复 TransactionAction、Navigation、ComponentReturn、receivePageFact/requirePageFact/receiveFact；119 个 Kotlin 文件指定符号反查为零。K01 已有效完成部分直接继承。每批报告实际 diff、删除/新增行、职责及测试；增长须说明。构建不等于真机。未证明可删的物理状态保留并列明证据。不得跨所有权文件施工；跨 A/B 接口变更留 C 阶段，原签名及旧消费者有效行为不得破坏。不得改规范或削弱测试。独立工作区、正常推送、禁止 force；阶段提交并核实远端 CI。不得接线宿主业务入口（另行裁决）。业务类与事务工厂虽未装配，不是删除对象。共同文档治理记录最终 C06 统一更新；各分支记录实际差异与未验证事项，不宣称核销。
A 分支 audit/host-native-retirement-20261216；B 分支 audit/host-native-retirement-k02-k06-20261217。本文不是宿主接线授权，不向 main 合并。
## C01 整合
双方完成各自独立验收后，固定两端实际 HEAD，与共同基线比较全部变更；只继承有效成果，不重复施工。验证未跨文件所有权，无冲突覆盖。正常整合并重新构建；未经授权不向 main 合入。
## C02 手势事实及重复接口
gesture/api/GestureAction.kt L134–195：tap/tapWithFacts、swipeUp/swipeUpWithFacts、submitDirect/submitDirectWithFacts 三组。119 Kotlin 文件扫描证实 WithFacts 仅定义、无消费者。最终每组保留一个实际入口；不得另加兼容接口。集中修改所有直接调用点。GestureListener onResult/onReceiptWaitStarted/onSegmentFact/onDrained 已有，保持真实物理回调；核实 gesture/execution/GestureEngine 实际回调、迟到回执及 drain 所有权。旧 TransactionAction 原基线 1564d1e2 L112–138、320–378 曾记录 ACTION_REQUESTED/RESULT/RECEIPT_WAIT_STARTED/SEGMENT/CHANNEL_RELEASED/SUBMISSION；最新上述四个核心事件名全仓无引用。对照观察规范确认等效记录及必要事实，不机械恢复旧 WAIT_ENDED 或旧等待管理。实际消费者直接提交真实事实，不给 gesture 增加 observation 依赖，不建中转管理层。精确签名及调用者修改需在 C02 开工前逐个冻结；不得把尚未裁决的观测策略交给 A/B 自行设计。保留 8000ms 调用预算、物理回执/排空、窗口/包名/目标/草稿安全；不改变算法及动作时序。
## C03 跨模块职责及接口
ProfileTransaction L319/514–535 的 browseDynamics/数量阈值决策归位：上级业务决定是否访问，资料读取真实数量，个人动态执行。阈值 >10 及原有各调用者策略不变；附近 factory L301–309 原 true、会话 L380–381 透传 selected.browsePersonalDynamics、招呼 L519 根据未绑定身份决定、私聊默认 false。先冻结真实调用方式与完整参数迁移，不能返回父页后为读取数量再次进入资料。不得增加通用策略引擎。
ConversationTransaction 私聊 FollowUps 及 advanceFollowUps 见 B04。先明确私聊如何在当前真实会话窗口调用实际图片/拦截事务，及内部事务可见性、公共会话边界；不允许 transactions 反向依赖 business。现有 PrivateReplyFollowUps 数据 API 不重建：privateReplyProgress/arm/withdraw/reserve/release/complete 原子持久化保留。保留全部阈值/优先级/预约/只读恢复及错误语义。具体最终签名尚未裁决，需单独核实并批准后施工，不得由 Codex 自行扩架构。
## C04 终态合同
统一一次子调用业务 outcome/status + returnedToParent + reason；取消及未知与真实业务结果区分。完成所有消费者迁移后才删除 finished/跨调用 completed/子实例缓存/execute(false) 取消续接；不删除单次调用内必要业务结果。DynamicDetailTransaction.execute Result? 如所有路径与消费者证明非空才改 Result，PersonalDynamic execute 同理。Profile/Message/Conversation 返回失败不能覆盖已成功业务结果。物理请求 UNKNOWN 不授权重放；缺页面证据不能伪造成功。检查四大主业务剩余 Flight/Visit、previous 状态比较、必要持久化及节点所有权。若需等待真实节点，遵守现有规则，不引入周期主动轮询、无界自旋或新管理机制。
## C05 全仓反向和正向
固定整合 SHA；逐文件检索旧符号及等效实现、接口定义与全部消费者、Gradle 旧目录，检查无新增代理。原扫描 119 Kotlin 文件全读成功，TransactionAction/ComponentReturn/Navigation/receivePageFact/requirePageFact/receiveFact 均零；factClock 三处无消费者。检查同步锁/volatile 实际线程归属而非机械删除。正向验证动态详情/个人动态（返回方向缺陷）/资料/附近/动态/私聊/招呼/消息/图片/拦截，故障记录及真实物理回执、资源释放、历史持久化。交叉验证父子返回、身份、安全、业务规则、未确认不重放。
## C06 治理记录
按 AGENTS 与治理政策更新 RESPONSIBILITY_MAP、AUDIT_REGISTER、AUDIT_CHECKPOINT、AUDIT_CLOSED_INDEX；只核销实证通过项，区分静态、构建、真机，记录固定 SHA。并行期间不重复登记。文档不能替代验证。
## C07 构建及设备
按仓库现有架构检测、测试、APK 构建和 CI，记录真实结果；设备未运行标 NOT_RUN。重要独立缺口：FreedomApplication.serviceChanged 只装配手势，FreedomAccessibilityService.onAccessibilityEvent 只日志；四大业务类及 createConversationTransaction/createProfileVisitTransaction/createMessageTransaction 在 119 Kotlin 文件中仅定义，无显式装配。职责图 L57 明示本专项不接线。不得把构建成功宣称为业务可运行；宿主直连装配另行授权，不新增调度/注册。若未接线无法真机闭环，明确阻塞，不擅自解决。
