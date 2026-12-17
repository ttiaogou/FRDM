# 云端 B 精细施工任务书
分支 audit/host-native-retirement-k02-k06-20261217。必须继承共同基线；仅负责以下六个生产文件。
# 共同施工约束
代码基线 72536f7c095da6457c58c76ba9539f0b532b4ed8；行号均指此提交，不是修改后的行号。先读 AGENTS.md、00 节、RESPONSIBILITY_MAP、治理三件套及涉及的 01–08 节。以实际源码定位符号。只做减法；不改业务规则、页面指纹、时间、手势算法、输入/发送安全、持久化合同，不新建管理层/兼容层/代理/目录（生产）。不恢复 TransactionAction、Navigation、ComponentReturn、receivePageFact/requirePageFact/receiveFact；119 个 Kotlin 文件指定符号反查为零。K01 已有效完成部分直接继承。每批报告实际 diff、删除/新增行、职责及测试；增长须说明。构建不等于真机。未证明可删的物理状态保留并列明证据。不得跨所有权文件施工；跨 A/B 接口变更留 C 阶段，原签名及旧消费者有效行为不得破坏。不得改规范或削弱测试。独立工作区、正常推送、禁止 force；阶段提交并核实远端 CI。不得接线宿主业务入口（另行裁决）。业务类与事务工厂虽未装配，不是删除对象。共同文档治理记录最终 C06 统一更新；各分支记录实际差异与未验证事项，不宣称核销。

## B01 消息事务
transactions/message/MessageTransaction.kt。
- L370 completed、L655–658 缓存再次 confirmReturn、L1103–1104 写缓存、L1213–1233 confirmReturn：一次执行交付实际消息结果与父页证据；不确认返回时保持 SENT/ALREADY_COMPLETED/NO_REPLY/SEND_UNKNOWN 原义，不重发。与 B04/05/06 原子修改，未迁移前不得删防重入缓存。MessageResult L77–83 finished 只在全部消费者迁移后删除或留 C04；保留 execute 签名。
- L668–684 claim/taskId/dispatched/confirmedCount 保留。L687–857 历史未知、持久化任务、草稿恢复、claim、sameRequest、resumeKnownFailure、failBeforeDispatch 均保留。
- L946–1051 输入、读回、reserveDispatch、目标重新定位、verifyDraft、verifySend、confirm、物理排空保护不改；L1110–1199 核实与恢复不可删除。不得把真实持久化所有权误当线程锁。
- 验收：已发送未返不重发、未知不重放、明确未派发才释放、已确认前缀不丢、取消不新增动作。

## B02 图片事务
transactions/conversation/ImageSendTransaction.kt。
- L68–69 confirmed 转发删，调用 readRoot。L184 move 的 step.submitted 续接仅在全部实际调用证明新动作、且 B04 不再重复进入后删；保留阶段 nextAction L89–93。
- L147–148 handBack 动作退休与 L365–367 finally 收敛；保留实际发送请求迟到证据，避免重复退休同一引用或提前释放未知动作。
- L32–40 step/sendAttempt/baseline/checkpoint/窗口/retryUsed 中真实证据保留；volatile 只在单线程所有权证明后删。L94–132 截图和原会话证据、L134–139 已知未派发释放、L252–356 持久化预约及实际重试保护不改。不得新增重试。
- 验收：预约失败无发送、明确未派发释放、可能已发送保持预约、图片结果未知不重放、实际回执及原会话证明独立。

## B03 拦截事务
transactions/conversation/InterceptionTransaction.kt。
- L50–51 confirmed 转发删；L53–63 排他页面证据保留。L65–111 两个 returnToComponent 收敛为必要局部复用，不复制三套管理代码；L139–140 noProgress 从设置返回会话、L215–217 关闭控制界面到设置/会话、L223–225 设置返回会话分别保留实际条件。一次动作，真实到达才交付；不新增补点。
- L124 step.submitted 同 B02 条件核销；L151/L231 退休归入 L234–236 finally，保留阶段释放 L113–117。L144–181 实际 status/returnedToParent/reason 与故障事实保留。
- 验收：已开启不重复开启、未开启按原流程、关闭及返回实际确认、取消和未知不重放。

## B04 公共会话
transactions/conversation/ConversationTransaction.kt。
- L277–278 confirmed 转发删除；L292–343 两个 returnToComponent 收敛进 L678–712 finishReturn；保留 sameChat/sourceMatches/chatBackControl、原会话锚点、窗口、派发前重定位和 RETURN_NO_PROGRESS/CONTROL_UNAVAILABLE。返回真实结果，不新增重试。
- L352–364 entry/back/anchors/chatWindow/contactId 是有效证据；message/messageResult/final/completed 及 followUpChild/Receipt 仅在所有消费者迁移后退役跨调用管理。L490–495 再次 execute(false) 随实际子调用退役，不误取消仍活跃请求。L373–407 profile 及 L389 的旧非终态续接仍依赖 A03；保持 ProfileTransaction 构造签名、finished/Result 旧合同，不能独立消除则留 C04。L583–655 与 B01 直接调用合同一起修改；保留原消息结果映射，返回未确认与发送结果独立。
- K03 私聊职责定位 L50–62 FollowUps、L219/235–243 action/选择、L412–488 advanceFollowUps、L560–582 消息前、L634–642 消息后、L659–667 异常。最终阈值/顺序/撤销/拦截后只读策略由私聊承担；数据接口原样保留。当前私聊模块依赖 transactions，而 ImageSendTransaction/InterceptionTransaction 为 internal；禁止反向依赖或为了迁移新建编排层。该跨模块接口设计尚未冻结，整个职责迁移留 C03 联合裁决，B04 不自行搬迁或删除策略。保留先图后拦截、未知图撤销拦截、阈值关闭时历史预约仍只读恢复、独立消息任务及持久化确认。
- L694–699 不同业务返回策略不能机械合并；与 B05/B06 明确实际处理后再收敛。未确认父页不启动 sibling。保留异常现场及结果事实。

## B05 私聊主业务
business/private-messages/main/PrivateMessagesBusiness.kt。
- L357–365 Flight、L399–400 再执行取消、L470–515 结果续接、L623–627 创建；与 B04 终态原子迁移，局部 selection/visit/receipt，读新根确认 Inbox 后按原规则更新持久化访问与 traversal。若 A03 尚有非终态合同导致无法独立终结，保留必要续接并列入 C04，不用新缓存替代。
- L303–318 previousAttempts/Scroll/Child/Result 比较改成实际执行结果驱动；不引入调度器。L406 synchronized 仅证明单业务执行线程且无跨线程调用后删除；Pending 的实际视口与回执证据保留。
- L82–244 Traversal SEEK_READ_BOUNDARY/SCAN_UP/HISTORY_DOWN/DONE，CompletedInbox L245–251、历史任务查找及清除 L539–562、同名和身份绑定 L590–616 必须保留。未证实完整覆盖不能清历史。L489–514 成功状态集合及实际访问清除保持。
- 私聊专属职责迁移由 C03 完成；B05 不改数据存储 API。

## B06 收到招呼
business/received-greetings/main/ReceivedGreetingsBusiness.kt。
- L182–195 Flight/Binding/flight、L226–227 再执行取消、L384–397 比较、L412–472 消费、L529–533 建立：随 B04 终态统一，直接局部绑定/访问/结果；旧资料非终态约束同 B05。L152 factClock 删除。
- L174–180 Ending、L212–217 close.confirmed：核销重复内存确认，保留 closingCheckpoint/commitRound 与实际确认；提交结果未知不得当作已完成。L292–319 原轮次关闭/导航语义不改。
- L259–290 returnToInbox 所有来源及未交付根在 finally 回收；只将确认目的节点移交 finish。找不到控件、未派发、未确认要真实记录；不自动补点。
- L437–465 持久化计数规则严格保留，NO_REPLY 不计发送，已完成任务依 ownsReplyTask 判断，丢失确认通过既有持久化记录核对。L515–522 原个人动态准入与消息请求不改（C03）。
- 验收：访问结果不重放、未返不计数、持久化确认失败不重复计数、实际关闭及返回证据。

## B07 验收
逐批独立构建及反向检查；仅六个生产文件，保留 A 旧接口，未能原子闭合的跨分支状态登记 C04。真实发送、历史访问、拦截、招呼计数保护验证。记录 diff/提交/CI/设备状态，不改 A 分支。